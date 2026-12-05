package com.meryem.ecommerce;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@TestPropertySource("/ecommerce-test.properties")
class EcommerceApplicationTests {

	@Test
	void contextLoads() {
	}

}
