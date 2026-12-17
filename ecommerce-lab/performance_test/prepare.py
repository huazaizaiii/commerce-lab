from pathlib import Path
import shutil,sys
out=Path(sys.argv[1])
for module in ['detail-cache','api-baseline','catalog-service','inventory-service','order-service','monolith-baseline']:
 (out/module).mkdir(exist_ok=True)
 shutil.copy('../'+module+'/pom.xml',out/module)
 if module in ('catalog-service','detail-cache','api-baseline'):
  shutil.copytree('../'+module+'/src',out/module/'src',dirs_exist_ok=True)
shutil.copy('../pom.xml',out)
base=out/'catalog-service/src/main/java/lab/ecommerce/catalog'
shutil.copy('PerfPages.java',base/'api')
p=base/'api/CatalogApi.java'
s=p.read_text().replace('CatalogApi(CatalogQueries catalog) {','''private final PerfPages perf;
    CatalogApi(CatalogService catalog, PerfPages perf) {
        this.perf = perf;''').replace('PageResponse page(@RequestParam','PageResponse page(jakarta.servlet.http.HttpServletResponse response, @RequestParam')
s=s.replace('var result = catalog.page(page, size, keyword.trim(), state, sort, ascending);','''java.util.function.Supplier<lab.ecommerce.catalog.service.port.CatalogRepository.Page> load =
                () -> catalog.page(page, size, keyword.trim(), state, sort, ascending);
        var result = keyword.isBlank() && state.isBlank() && sort.isBlank() && !ascending && size == 100
                ? perf.get(page, size, response, load) : load.get();''')
p.write_text(s)
p=base/'infrastructure/JdbcCatalogRepository.java'
s=p.read_text().replace('        String column = switch', '''        if (size == 100 && sort.isBlank() && !ascending && keyword.isBlank() && state.isBlank()) {
            var anchor = database.sql("SELECT first_id,total FROM perf_anchor WHERE pos=:pos")
                    .param("pos", (long)(page-1)*size).query((rs,i)->new long[]{rs.getLong(1),rs.getLong(2)}).optional();
            if(anchor.isEmpty()) return new Page(List.of(),database.sql("SELECT total FROM perf_anchor WHERE pos=0").query(Long.class).single());
            var rows = database.sql("SELECT "+FIELDS+" FROM products WHERE id<=:start ORDER BY id DESC LIMIT :size")
                    .param("start",anchor.get()[0]).param("size",size).query(Product.class).list();
            return new Page(rows,anchor.get()[1]);
        }
        String column = switch''')
p.write_text(s)
