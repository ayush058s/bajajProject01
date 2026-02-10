package com.example.bfhl_api.controller;

import com.example.bfhl_api.dto.ApiResponse;
import com.example.bfhl_api.service.BfhlService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@CrossOrigin(origins = "*")
public class BfhlController {

    private final BfhlService service;

    public BfhlController(BfhlService service) {
        this.service = service;
    }

    @PostMapping("/bfhl")
    public ResponseEntity<ApiResponse<?>> handle(@RequestBody Map<String, Object> body) {
        return service.process(body);
    }

    @GetMapping("/health")
    public ResponseEntity<ApiResponse<Void>> health() {
        return ResponseEntity.ok(
                new ApiResponse<>(true, service.getEmail(), null)
        );
    }
}
