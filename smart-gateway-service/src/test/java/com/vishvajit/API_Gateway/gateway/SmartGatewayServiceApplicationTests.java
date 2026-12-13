package com.vishvajit.API_Gateway.gateway;

import com.vishvajit.API_Gateway.gateway.client.ManagementApiClient;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
		"management.api.username=ci-gateway",
		"management.api.password=ci-password",
		"management.api.base-url=http://localhost:8082",
		"gateway.kafka.configuration-topic=ci-gateway-configuration",
		"gateway.kafka.configuration-group=ci-gateway-test",
		"spring.kafka.bootstrap-servers=localhost:9092",
		"spring.kafka.listener.auto-startup=false"
})
class SmartGatewayServiceApplicationTests {

	@MockitoBean
	ManagementApiClient managementApiClient;

	@MockitoBean
	KafkaAdmin kafkaAdmin;

	@Test
	void contextLoads() {
	}

}
