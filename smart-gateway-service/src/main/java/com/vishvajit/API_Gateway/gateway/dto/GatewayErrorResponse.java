package com.vishvajit.API_Gateway.gateway.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpHeaders;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class GatewayErrorResponse {

    private int statusCode;
    private String message;
    private String correlationId;
    private LocalDateTime timeStamp;

}
