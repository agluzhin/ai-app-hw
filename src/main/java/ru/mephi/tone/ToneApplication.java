package ru.mephi.tone;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
@RestController
public class ToneApplication {
    private final Classifier model;
    private final MeterRegistry metrics;

    public ToneApplication(Classifier model, MeterRegistry metrics) {
        this.model = model;
        this.metrics = metrics;
        for (String label : new String[]{"positive", "negative", "neutral"}) {
            metrics.counter("tone.predictions", "sentiment", label);
        }
    }

    public static void main(String[] args) {
        SpringApplication.run(ToneApplication.class, args);
    }

    record Prediction(String sentiment) {}

    @GetMapping("/api/sentiment")
    Prediction predict(@RequestParam String text) {
        if (text.isBlank() || text.length() > 2048) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ожидается от 1 до 2048 символов");
        }
        String label = model.predict(text);
        metrics.counter("tone.predictions", "sentiment", label).increment();
        return new Prediction(label);
    }
}
