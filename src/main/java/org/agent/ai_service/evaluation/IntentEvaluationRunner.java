package org.agent.ai_service.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.agent.ai_service.intent.IntentClassifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class IntentEvaluationRunner implements ApplicationRunner {
    private final IntentClassifier classifier;
    private final ObjectMapper objectMapper;

    @Value("${evaluation.report:target/evaluation/intent-report.json}")
    private String reportPath;

    @Value("${spring.ai.ollama.chat.options.model:unknown}")
    private String model;

    public IntentEvaluationRunner(IntentClassifier classifier, ObjectMapper objectMapper) {
        this.classifier = classifier;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        byte[] dataset;
        try (InputStream input = new ClassPathResource("evaluation/intent-v1.tsv").getInputStream()) {
            dataset = input.readAllBytes();
        }
        String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dataset));
        IntentEvaluationReport report = new IntentEvaluator(classifier)
                .evaluate(IntentDatasetReader.read(dataset), sha256, model);
        Path output = Path.of(reportPath).toAbsolutePath();
        if (output.getParent() != null) {
            Files.createDirectories(output.getParent());
        }
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), report);
        System.out.printf("Intent evaluation: status=%s, samples=%d, correct=%d, errors=%d, accuracy=%.2f%%, report=%s%n",
                report.status(), report.total(), report.correct(), report.predictionErrors(),
                report.accuracy() * 100, output);
        if ("INVALID".equals(report.status())) {
            throw new IllegalStateException("No model predictions succeeded; inspect Ollama connectivity and model name");
        }
    }
}
