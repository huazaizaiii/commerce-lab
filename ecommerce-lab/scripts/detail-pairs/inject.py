from pathlib import Path
def install(mod,stage,s,package):
    n=int(stage[1:])
    assert 3<=n<=9
    table,column,kind={'catalog':('products','id','Product'),'order':('orders','id','Order'),'inventory':('stock','product_id','StockLevel')}[mod]
    source=Path('DetailReader.java.in').read_text()
    for name,value in [('MODULE',mod),('TABLE',table),('COLUMN',column),('TYPE',kind)]:
        source=source.replace('@'+name+'@',value)
    for start,flag in enumerate(['NEGATIVE','BLOOM','LEASE','JITTER','GATE','LOCAL'],4):
        source=source.replace('@'+flag+'@',str(n>=start).lower())
    (package/'api/DetailReader.java').write_text(source)
    s=s.replace('@RestController\nclass '+mod.title()+'Api {','@RestController\nclass '+mod.title()+'Api {\n    @org.springframework.beans.factory.annotation.Autowired private DetailReader reader;')
    if mod=='inventory':
        service=package/'service/InventoryQueries.java'
        st=service.read_text().replace('    public StockLevel read(','''    public java.util.Optional<StockLevel> lookup(long id) {
        return repository.read(id);
    }
    public InventoryFailure missing() { return new InventoryFailure(Reason.NOT_FOUND); }
    public StockLevel read(''')
        service.write_text(st)
        return s.replace('StockLevel stock = inventory.read(productId);','StockLevel stock = reader.get(productId, inventory::lookup).orElseThrow(inventory::missing);')
    var='catalog' if mod=='catalog' else 'orders'
    return s.replace('return '+var+'.find(id).map','return reader.get(id, '+var+'::find).map')
