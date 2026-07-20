package com.example.springmigrate.config.utils;

import lombok.Getter;
import lombok.Setter;


@Setter
@Getter
public class ApiUrl {

    private final String baseUrl;

    public ApiUrl(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }
}
