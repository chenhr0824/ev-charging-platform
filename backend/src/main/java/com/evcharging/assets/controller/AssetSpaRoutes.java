package com.evcharging.assets.controller;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Vue entry points owned by the A module. */
@Configuration
public class AssetSpaRoutes implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String path : new String[]{"/assets", "/assets/change-requests", "/assets/operators",
                "/assets/stations", "/assets/piles", "/assets/guns", "/assets/status", "/assets/history",
                "/assets/acceptances", "/assets/requests", "/assets/reviews"}) {
            registry.addViewController(path).setViewName("forward:/index.html");
        }
    }
}
