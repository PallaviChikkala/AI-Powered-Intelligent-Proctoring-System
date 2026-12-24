package com.university.proctoring.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

@Configuration
public class WebMvcStaticConfig implements WebMvcConfigurer {

    @Value("${app.storage.local-dir:uploads}")
    private String localDir;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Only expose non-sensitive assets publicly; ID cards and evidence are served via authenticated endpoints.
        Path studyMaterialsPath = Paths.get(localDir, "study-materials").toAbsolutePath().normalize();
        registry.addResourceHandler("/uploads/study-materials/**")
                .addResourceLocations(studyMaterialsPath.toUri().toString());
    }
}
