package com.example.springmigrate.config;

import com.example.springmigrate.config.utils.ApiUrl;
import com.example.springmigrate.config.utils.RetrofitClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration

public class CustomAppConfiguration {

    /**
     * Resolves the API base URL. Precedence (highest first):
     * <ol>
     *     <li>Second CLI argument: {@code java -jar migrate.jar <ruta> <url>}</li>
     *     <li>{@code app.api-url} in application.properties (or an env var/-D override
     *     of it, per standard Spring property resolution)</li>
     * </ol>
     *
     * @param arguments CLI arguments
     * @param defaultApiUrl value of {@code app.api-url}
     * @return resolved API URL
     */
    @Bean
    public ApiUrl getApiURL(ApplicationArguments arguments,
                             @Value("${app.api-url:http://localhost:9004}") String defaultApiUrl) {

        ApiUrl apiUrl = new ApiUrl(defaultApiUrl);

        if (arguments.getSourceArgs().length == 2) {
            apiUrl = new ApiUrl(arguments.getSourceArgs()[1]);
        }

        return apiUrl;
    }


    @Bean
    public RetrofitClient retrofitClient(ApiUrl apiUrl) {
        return new RetrofitClient(apiUrl);
    }
}
