package lab.ecommerce.inventory.domain;

import java.util.Locale;

public record StockAdjustment(long productId, int quantity, String warehouseCode,
                              Integer reservedQuantity, Integer reorderPoint) {
    public StockAdjustment {
        if (productId < 1 || quantity < 0 || (reservedQuantity != null && reservedQuantity < 0)
                || (reorderPoint != null && reorderPoint < 0)) {
            throw new InventoryRuleViolation("商品 ID 必须为正数，库存、预留和补货点不能为负数");
        }
        if (warehouseCode != null) {
            warehouseCode = warehouseCode.strip().toUpperCase(Locale.ROOT);
            if (!warehouseCode.matches("[A-Z0-9][A-Z0-9_-]{0,31}")) {
                throw new InventoryRuleViolation("仓库编码需以字母或数字开头，最多 32 位，可包含 _ -");
            }
        }
    }
}
