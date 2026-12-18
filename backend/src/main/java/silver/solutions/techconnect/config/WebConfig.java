package silver.solutions.techconnect.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import silver.solutions.techconnect.security.UploadLimit;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final UploadLimit uploadLimit;

    public WebConfig(UploadLimit uploadLimit) {
        this.uploadLimit = uploadLimit;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(uploadLimit);
    }
}
