package lab.ecommerce.inventory;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

import lab.ecommerce.baseline.ApiDelay;
import lab.ecommerce.detail.DetailConfiguration;
import lab.ecommerce.detail.DetailTable;
import lab.ecommerce.inventory.domain.StockLevel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@Import({lab.ecommerce.platform.Platform.class, ApiDelay.class, DetailConfiguration.class})
@OpenAPIDefinition(info = @Info(title = "Commerce Lab Inventory API", version = "1.0"))
public class InventoryApplication {
    @Bean
    DetailTable<StockLevel> detailTable() {
        return new DetailTable<>(StockLevel.class, "stock", "product_id");
    }

    public static void main(String[] args) {
        SpringApplication.run(InventoryApplication.class, args);
    }
}
