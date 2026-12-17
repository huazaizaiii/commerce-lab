package lab.ecommerce.catalog.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import lab.ecommerce.catalog.service.port.CatalogRepository.Page;

// Isolated, immutable snapshot benchmark. The runner ends the read phase before any CRUD writes.
@Component
class PerfPages {
    final int stage = Integer.parseInt(System.getenv("STAGE"));
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Map<String, Entry> local = Collections.synchronizedMap(new LinkedHashMap<>(128, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, PerfPages.Entry> e) { return size() > 128; }
    });
    record Entry(Page page, long expires) {}
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end", Long.class);
    private final int limit = Integer.parseInt(System.getenv().getOrDefault("PERF_LIMIT","6000"));
    private long last = System.nanoTime();
    private double tokens = 1;
    private synchronized boolean take() {
        long now=System.nanoTime();
        tokens=Math.min(Math.max(1,limit/20),tokens+(now-last)*1e-9*limit);
        last=now;
        if(tokens<1)return false;
        tokens--;
        return true;
    }
    PerfPages(StringRedisTemplate redis,ObjectMapper mapper){this.redis=redis;this.mapper=mapper;}
    private Page reply(HttpServletResponse r,String src,Page page){
        r.setHeader("X-Perf",src);
        return page;
    }
    private Page read(String key) throws java.io.IOException {
        String json = redis.opsForValue().get(key);
        return json==null ? null : mapper.readValue(json,Page.class);
    }
    private Page save(String key,Page page){
        if(stage>=7) local.put(key,new Entry(page,System.nanoTime()+1_000_000_000L));
        return page;
    }
    Page get(int number,int size,HttpServletResponse response,Supplier<Page> load) {
        if(stage<4) return reply(response,"db",load.get());
        String key="pt:"+stage+":"+size+":"+number;
        if(stage>=7){
            Entry e=local.get(key);
            if(e!=null && e.expires()>System.nanoTime()) return reply(response,"local",e.page());
        }
        if(stage>=6 && !take()){
            try {
                Page fallback=read("stale:"+key);
                if(fallback!=null)return reply(response,"stale",fallback);
            }catch(Exception ignored){}
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        String lock="lock:"+key, token=null;
        try {
            Page found=read(key);
            if(found!=null)return reply(response,"redis",save(key,found));
            if(stage>=5){
                String id=UUID.randomUUID().toString();
                for(int i=0;i<60;i++){
                    if(Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock,id,Duration.ofSeconds(5)))){
                        token=id;
                        break;
                    }
                    Thread.sleep(5);
                    found=read(key);
                    if(found!=null)return reply(response,"merged",save(key,found));
                }
                if(token==null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
                found=read(key);
                if(found!=null)return reply(response,"merged",save(key,found));
            }
            Page fresh=load.get();
            if(!fresh.items().isEmpty()||stage>=5){
                String json=mapper.writeValueAsString(fresh);
                int ttl=fresh.items().isEmpty()?10:stage==4?60:ThreadLocalRandom.current().nextInt(50,71);
                redis.opsForValue().set(key,json,Duration.ofSeconds(ttl));
                if(stage>=6)redis.opsForValue().set("stale:"+key,json,Duration.ofSeconds(120));
            }
            return reply(response,"db",save(key,fresh));
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }catch(java.io.IOException ex){throw new IllegalStateException(ex);}
        finally{if(token!=null)redis.execute(RELEASE,List.of(lock),token);}
    }
}
