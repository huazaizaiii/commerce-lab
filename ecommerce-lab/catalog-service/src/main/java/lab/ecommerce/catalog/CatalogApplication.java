package lab.ecommerce.catalog;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

import lab.ecommerce.baseline.ApiDelay;
import lab.ecommerce.detail.DetailConfiguration;
import lab.ecommerce.detail.DetailTable;
import lab.ecommerce.catalog.domain.Product;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@Import({lab.ecommerce.platform.Platform.class, ApiDelay.class, DetailConfiguration.class})
@OpenAPIDefinition(info = @Info(title = "Commerce Lab Catalog API", version = "1.0"))
public class CatalogApplication {
    @Bean
    DetailTable<Product> detailTable() {
        return new DetailTable<>(Product.class, "products", "id");
    }

    public static void main(String[] args) {
        SpringApplication.run(CatalogApplication.class, args);
    }
}
