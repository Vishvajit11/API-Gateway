package com.vishvajit.API_Gateway.management.dto.responseDTO;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class ApiKeyResponse {

    private Long organizationId;
    private String apiKey;
}
