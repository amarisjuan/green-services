package com.greenservices.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Permite que un front (React, Angular…) en otro puerto consuma la API. */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Value("${green.cors-origenes:http://localhost:3000,http://localhost:5173,http://localhost:4200}")
    private String[] origenes;

    @Override
    public void addCorsMappings(CorsRegistry r) {
        r.addMapping("/api/**").allowedOrigins(origenes).allowedMethods("GET", "POST", "PUT");
    }
}
