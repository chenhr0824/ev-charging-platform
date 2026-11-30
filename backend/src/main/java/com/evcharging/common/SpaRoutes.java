package com.evcharging.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Entry points served by the Vue router when the build is packaged in the JAR. */
@Configuration
public class SpaRoutes implements WebMvcConfigurer {
    public static final String[] PAGES = {"/service-requests", "/login", "/register", "/connection", "/forbidden", "/orders",
            "/orders/{id}", "/stations/map", "/billing/rules", "/billing/summary", "/monitoring", "/alarms",
            "/work-orders", "/fleets", "/fleets/{id}", "/me/profile", "/me/vehicles", "/me/wallet",
            "/me/coupons", "/me/invoices", "/admin/roles", "/admin/identity", "/admin/coupon-activities",
            "/settlements", "/settlements/{id}", "/invoice-applications"};

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String path : PAGES) registry.addViewController(path).setViewName("forward:/index.html");
    }
}
