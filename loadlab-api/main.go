package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"
)

type Config struct {
	Seed, Start                                   int
	Target, Method, Body                          string
	Workers, Rate, Seconds, Limit, Timeout, Range int
}
type Point struct{ Second, Count, Failed int }
type Report struct {
	State                                 string
	Started                               time.Time
	Elapsed                               float64
	Count, Success, Active, P50, P95, P99 int
	Codes                                 map[string]int
	Series                                []Point
}
type Run struct {
	sync.Mutex
	Report
	config Config
	hist   []int
	cancel context.CancelFunc
}

func allowed(s string) bool {
	u, e := url.Parse(s)
	if e != nil || u.Scheme != "http" || u.User != nil || u.Fragment != "" || (u.Hostname() != "127.0.0.1" && u.Hostname() != "localhost") {
		return false
	}
	for _, p := range strings.Split("8080,8081,8082,8083,18083,8791,"+os.Getenv("LOADLAB_PORTS"), ",") {
		if p != "" && p == u.Port() {
			return true
		}
	}
	return false
}
func expand(s string, i, n int) string {
	return strings.NewReplacer("{{id}}", strconv.Itoa((i-1)%n+1), "{{seq}}", strconv.Itoa(i)).Replace(s)
}
func (c Config) targetAt(i int) string {
	target := strings.ReplaceAll(c.Target, "{{index}}", strconv.Itoa(max(c.Start, 1)+i-1))
	return expand(target, i, c.Range)
}
func (c Config) hasBody() bool { return c.Method == "POST" || c.Method == "PUT" }
func (c Config) valid() bool {
	if c.Range < 1 || c.Range > 100000000 || c.Workers < 1 || c.Workers > 1000 || c.Rate < 0 || c.Seconds < 1 || c.Seconds > 3600 || c.Timeout < 10 || c.Timeout > 30000 || c.Limit < 0 || c.Limit > 10000000 {
		return false
	}
	if !allowed(c.Target) || len(c.Target) > 4096 || len(c.Body) > 32768 {
		return false
	}
	if c.Start < 0 || c.Start > 1000000000 {
		return false
	}
	if c.Method == "GET" || c.Method == "DELETE" {
		return true
	}
	if !c.hasBody() || c.Seed < 0 || c.Seed > 2147483647 {
		return false
	}
	_, ok := c.render(1)
	return ok
}
func (r *Run) record(code string, ms int) {
	r.Lock()
	defer r.Unlock()
	r.Active--
	if code == "" {
		return
	}
	r.Count++
	r.Codes[code]++
	r.hist[min(ms, len(r.hist)-1)]++
	sec := int(time.Since(r.Started).Seconds())
	for len(r.Series) <= sec {
		r.Series = append(r.Series, Point{Second: len(r.Series)})
	}
	b := &r.Series[sec]
	b.Count++
	if strings.HasPrefix(code, "2") {
		r.Success++
	} else {
		b.Failed++
	}
}
func (r *Run) execute(ctx context.Context) {
	c := r.config
	tr := &http.Transport{DialContext: dialLocal, MaxIdleConns: c.Workers, MaxIdleConnsPerHost: c.Workers, IdleConnTimeout: 30 * time.Second, DisableCompression: true}
	defer tr.CloseIdleConnections()
	cl := http.Client{Timeout: time.Duration(c.Timeout) * time.Millisecond, Transport: tr, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	jobs := make(chan int)
	var wg sync.WaitGroup
	for w := 0; w < c.Workers; w++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for i := range jobs {
				if ctx.Err() != nil {
					return
				}
				r.Lock()
				r.Active++
				r.Unlock()
				start := time.Now()
				var body io.Reader
				if c.hasBody() {
					payload, ok := c.render(i)
					if !ok {
						r.record("模板错误", 0)
						continue
					}
					body = strings.NewReader(payload)
				}
				target := strings.Replace(c.targetAt(i), "http://localhost:", "http://127.0.0.1:", 1)
				req, err := http.NewRequestWithContext(ctx, c.Method, target, body)
				code := "网络错误"
				if err == nil {
					if body != nil {
						req.Header.Set("Content-Type", "application/json")
					}
					res, e := cl.Do(req)
					if e == nil {
						_, e = io.Copy(io.Discard, res.Body)
						res.Body.Close()
						if e == nil {
							code = strconv.Itoa(res.StatusCode)
						}
					}
					if e != nil && ctx.Err() != nil {
						code = ""
					} else if os.IsTimeout(e) {
						code = "超时"
					}
				}
				r.record(code, int(time.Since(start).Milliseconds()))
			}
		}()
	}
	deadline := r.Started.Add(time.Duration(c.Seconds) * time.Second)
	send, stop := context.WithDeadline(ctx, deadline)
	defer stop()
	dispatch(send, jobs, c)
	close(jobs)
	wg.Wait()
	r.Lock()
	defer r.Unlock()
	r.Elapsed = time.Since(r.Started).Seconds()
	r.State = "done"
	if ctx.Err() != nil {
		r.State = "stopped"
	}
	r.cancel()
}
func (r *Run) snapshot() Report {
	r.Lock()
	defer r.Unlock()
	s := r.Report
	if s.State == "running" {
		s.Elapsed = time.Since(s.Started).Seconds()
	}
	s.Codes = map[string]int{}
	for k, v := range r.Codes {
		s.Codes[k] = v
	}
	s.Series = append([]Point{}, r.Series...)
	sum := 0
	for ms, n := range r.hist {
		if sum*100 < s.Count*50 {
			s.P50 = ms
		}
		if sum*100 < s.Count*95 {
			s.P95 = ms
		}
		if sum*100 < s.Count*99 {
			s.P99 = ms
		}
		sum += n
		if sum*100 >= s.Count*99 {
			break
		}
	}
	return s
}
func controller() http.HandlerFunc {
	var mu sync.Mutex
	var run *Run
	return func(w http.ResponseWriter, q *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		w.Header().Set("Cache-Control", "no-store")
		if q.Method == "POST" && q.Header.Get("X-Loadlab") != "1" {
			http.Error(w, "缺少控制请求头", 403)
			return
		}
		switch q.Method + " " + q.URL.Path {
		case "POST /api/start", "POST /api/preview":
			var c Config
			if json.NewDecoder(http.MaxBytesReader(w, q.Body, 65536)).Decode(&c) != nil || !c.valid() {
				http.Error(w, "请检查本机端口、参数范围、JSON 和模板占位符", 400)
				return
			}
			if q.URL.Path == "/api/preview" {
				if !c.hasBody() {
					http.Error(w, "仅支持 POST 和 PUT", 400)
					return
				}
				var rows []json.RawMessage
				for i := 1; i <= 3 && (c.Limit == 0 || i <= c.Limit); i++ {
					s, ok := c.render(i)
					if !ok {
						http.Error(w, "模板无效", 400)
						return
					}
					rows = append(rows, json.RawMessage(s))
				}
				w.Header().Set("Content-Type", "application/json")
				json.NewEncoder(w).Encode(rows)
				return
			}
			if run != nil && run.snapshot().State == "running" {
				http.Error(w, "已有测试运行中", 409)
				return
			}
			ctx, cancel := context.WithCancel(context.Background())
			run = &Run{Report: Report{State: "running", Started: time.Now(), Codes: map[string]int{}}, config: c, cancel: cancel, hist: make([]int, c.Timeout+1)}
			go run.execute(ctx)
		case "POST /api/stop":
			if run != nil {
				run.cancel()
			}
		case "GET /api/status":
		default:
			http.NotFound(w, q)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		if run == nil {
			fmt.Fprint(w, `{"State":"idle","Codes":{},"Series":[]}`)
			return
		}
		json.NewEncoder(w).Encode(struct {
			Report
			Config Config
		}{run.snapshot(), run.config})
	}
}
func demo(w http.ResponseWriter, q *http.Request) {
	select {
	case <-q.Context().Done():
		return
	case <-time.After(40 * time.Millisecond):
	}
	if q.URL.Path == "/recovery" && time.Now().Unix()%15 < 3 {
		http.Error(w, "unavailable", 503)
		return
	}
	fmt.Fprint(w, "ok")
}
func main() {
	go func() { log.Println(http.ListenAndServe("127.0.0.1:8791", http.HandlerFunc(demo))) }()
	addr := "127.0.0.1:8790"
	if os.Getenv("LOADLAB_CONTAINER") == "1" {
		addr = ":8790"
	}
	log.Fatal(http.ListenAndServe(addr, controller()))
}
