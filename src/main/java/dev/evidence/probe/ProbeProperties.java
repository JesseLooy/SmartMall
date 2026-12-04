package dev.evidence.probe;
import org.springframework.boot.context.properties.ConfigurationProperties;
@ConfigurationProperties("probe")
public record ProbeProperties(String mode,String token,String approvalToken,String nacosUrl,String nacosNamespace,String nacosGroup,
        String recoveryUrl,String recoveryToken,boolean recoveryEnabled,
        String vectorUrl,String vectorUser,String vectorPassword,String ollamaUrl,String embeddingModel,int embeddingDimensions) {
    public boolean sample() {
        return "demo".equals(mode) || "sample".equals(mode);
    }
}
