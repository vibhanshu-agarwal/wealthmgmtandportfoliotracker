package com.wealth.insight.adapter.in.web;

import com.wealth.catalog.UnsupportedAssetException;
import com.wealth.insight.domain.AdvisorUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AdvisorUnavailableException.class)
    public ResponseEntity<Map<String, Object>> handleAdvisorUnavailable(
            AdvisorUnavailableException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "AI advisor unavailable",
                "retryable", true
        ));
    }

    @ExceptionHandler(UnsupportedAssetException.class)
    public ResponseEntity<Map<String, Object>> handleUnsupportedAsset(UnsupportedAssetException ex) {
        return ResponseEntity.unprocessableEntity().body(Map.of(
                "error", "unsupported_asset",
                "ticker", ex.ticker(),
                "catalogVersion", ex.catalogVersion()));
    }
}
