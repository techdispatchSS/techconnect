package silver.solutions.techconnect;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import silver.solutions.techconnect.config.TechConnectProperties;
import silver.solutions.techconnect.integration.freshdesk.FreshdeskProperties;
import silver.solutions.techconnect.integration.push.PushProperties;
import silver.solutions.techconnect.integration.routes.RoutesProperties;

@SpringBootApplication
@EnableConfigurationProperties({
    TechConnectProperties.class, FreshdeskProperties.class, PushProperties.class, RoutesProperties.class
})
public class TechConnectApplication {

	public static void main(String[] args) {
		SpringApplication.run(TechConnectApplication.class, args);
	}

}
