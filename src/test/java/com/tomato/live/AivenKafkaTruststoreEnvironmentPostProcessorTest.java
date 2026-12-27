package com.tomato.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tomato.live.config.AivenKafkaTruststoreEnvironmentPostProcessor;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

class AivenKafkaTruststoreEnvironmentPostProcessorTest {
    @TempDir
    Path tempDirectory;

    @Test
    void localPlaintextKafkaDoesNotRequireOrCreateTruststore() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.kafka.bootstrap-servers", "kafka:9092")
                .withProperty("spring.kafka.properties.security.protocol", "PLAINTEXT");

        postProcessor().postProcessEnvironment(environment, new SpringApplication());

        assertFalse(environment.containsProperty(
                "spring.kafka.properties.ssl.truststore.location"));
    }

    @Test
    void remoteKafkaRejectsMissingTlsAndCaConfiguration() {
        MockEnvironment plaintext = new MockEnvironment()
                .withProperty("spring.kafka.bootstrap-servers", "broker.example:9092");
        assertThrows(IllegalStateException.class,
                () -> postProcessor().postProcessEnvironment(plaintext, new SpringApplication()));

        MockEnvironment missingCa = new MockEnvironment()
                .withProperty("spring.kafka.bootstrap-servers", "broker.example:9092")
                .withProperty("spring.kafka.properties.security.protocol", "SASL_SSL")
                .withProperty("app.kafka.aiven-ca-file",
                        tempDirectory.resolve("missing-ca.pem").toString());
        assertThrows(IllegalStateException.class,
                () -> postProcessor().postProcessEnvironment(missingCa, new SpringApplication()));
    }

    @Test
    void remoteTlsKafkaGetsPkcs12TruststoreContainingConfiguredCa() throws Exception {
        Path caFile = createTestCaCertificate();
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.kafka.bootstrap-servers", "broker.example:9092")
                .withProperty("spring.kafka.properties.security.protocol", "SASL_SSL")
                .withProperty("app.kafka.aiven-ca-file", caFile.toString());

        postProcessor().postProcessEnvironment(environment, new SpringApplication());

        assertEquals("PKCS12",
                environment.getProperty("spring.kafka.properties.ssl.truststore.type"));
        String truststoreLocation =
                environment.getProperty("spring.kafka.properties.ssl.truststore.location");
        assertTrue(truststoreLocation != null);
        char[] password =
                environment.getProperty("spring.kafka.properties.ssl.truststore.password").toCharArray();
        KeyStore truststore = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(Path.of(truststoreLocation))) {
            truststore.load(input, password);
        }
        assertTrue(truststore.containsAlias("aiven-ca-0"));
    }

    private Path createTestCaCertificate() throws Exception {
        String keytoolName = System.getProperty("os.name").toLowerCase().contains("win")
                ? "keytool.exe"
                : "keytool";
        Path keytool = Path.of(System.getProperty("java.home"), "bin", keytoolName);
        Path keyStore = tempDirectory.resolve("test-ca.p12");
        Path certificate = tempDirectory.resolve("test-ca.pem");
        String password = java.util.UUID.randomUUID().toString();

        runKeytool(List.of(
                keytool.toString(), "-genkeypair", "-noprompt",
                "-alias", "test-ca", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=Tomato Test CA", "-validity", "30",
                "-ext", "BC=ca:true", "-storetype", "PKCS12",
                "-keystore", keyStore.toString(), "-storepass", password, "-keypass", password));
        runKeytool(List.of(
                keytool.toString(), "-exportcert", "-rfc", "-alias", "test-ca",
                "-keystore", keyStore.toString(), "-storepass", password,
                "-file", certificate.toString()));
        return certificate;
    }

    private static void runKeytool(List<String> command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        assertTrue(process.waitFor(Duration.ofSeconds(30).toMillis(), TimeUnit.MILLISECONDS),
                "keytool command timed out");
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.exitValue(), output);
    }

    private static AivenKafkaTruststoreEnvironmentPostProcessor postProcessor() {
        return new AivenKafkaTruststoreEnvironmentPostProcessor();
    }
}
