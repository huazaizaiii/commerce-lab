package lab.ecommerce.inventory.api;

import lab.ecommerce.inventory.domain.StockLevel;

record Stock(long productId, int quantity, String warehouseCode, int reservedQuantity, int reorderPoint,
             long onHand, boolean lowStock, long version, Long updatedAt) {
    static Stock from(StockLevel stock) {
        return new Stock(stock.productId(), stock.quantity(), stock.warehouseCode(), stock.reservedQuantity(),
                stock.reorderPoint(), stock.onHand(), stock.lowStock(), stock.version(), stock.updatedAt());
    }
}
