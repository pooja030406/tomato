package com.tomato.live.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

public final class AivenKafkaTruststoreEnvironmentPostProcessor
        implements EnvironmentPostProcessor, Ordered {
    static final String CA_FILE_PROPERTY = "app.kafka.aiven-ca-file";
    static final String DEFAULT_CA_FILE = "/etc/secrets/aiven-ca.pem";
    private static final String BOOTSTRAP_SERVERS_PROPERTY = "spring.kafka.bootstrap-servers";
    private static final String SECURITY_PROTOCOL_PROPERTY = "spring.kafka.properties.security.protocol";
    private static final String TRUSTSTORE_PROPERTY_PREFIX = "spring.kafka.properties.ssl.truststore.";

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String bootstrapServers = environment.getProperty(BOOTSTRAP_SERVERS_PROPERTY, "localhost:9092");
        boolean localBootstrap = isLocalBootstrap(bootstrapServers);
        String protocol = environment.getProperty(SECURITY_PROTOCOL_PROPERTY, "").trim().toUpperCase(Locale.ROOT);

        if (localBootstrap && !requiresTls(protocol)) {
            return;
        }
        if (!requiresTls(protocol)) {
            throw new IllegalStateException(
                    "Remote Kafka requires security.protocol=SSL or SASL_SSL; refusing an unsecured connection.");
        }

        Path caFile = Path.of(environment.getProperty(CA_FILE_PROPERTY, DEFAULT_CA_FILE));
        if (!Files.isRegularFile(caFile) || !Files.isReadable(caFile)) {
            throw new IllegalStateException(
                    "Kafka TLS requires a readable Aiven CA certificate file at " + caFile + ".");
        }

        Truststore truststore;
        try {
            truststore = createTruststore(caFile);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Could not create the Kafka PKCS12 truststore from the Aiven CA file.", e);
        }

        Map<String, Object> properties = new HashMap<>();
        properties.put(TRUSTSTORE_PROPERTY_PREFIX + "location", truststore.location());
        properties.put(TRUSTSTORE_PROPERTY_PREFIX + "type", "PKCS12");
        properties.put(TRUSTSTORE_PROPERTY_PREFIX + "password", truststore.password());
        environment.getPropertySources().addFirst(new MapPropertySource("aivenKafkaTruststore", properties));
    }

    private static boolean requiresTls(String protocol) {
        return "SSL".equals(protocol) || "SASL_SSL".equals(protocol);
    }

    private static boolean isLocalBootstrap(String bootstrapServers) {
        for (String server : bootstrapServers.split(",")) {
            String address = server.trim();
            int schemeEnd = address.indexOf("://");
            if (schemeEnd >= 0) {
                address = address.substring(schemeEnd + 3);
            }
            int pathStart = address.indexOf('/');
            if (pathStart >= 0) {
                address = address.substring(0, pathStart);
            }

            String host;
            if (address.startsWith("[")) {
                int closingBracket = address.indexOf(']');
                host = closingBracket >= 0 ? address.substring(1, closingBracket) : address;
            } else {
                int portSeparator = address.lastIndexOf(':');
                host = portSeparator >= 0 ? address.substring(0, portSeparator) : address;
            }

            if (!("localhost".equalsIgnoreCase(host)
                    || "127.0.0.1".equals(host)
                    || "::1".equals(host)
                    || "kafka".equalsIgnoreCase(host))) {
                return false;
            }
        }
        return true;
    }

    private static Truststore createTruststore(Path caFile) throws IOException, GeneralSecurityException {
        byte[] passwordBytes = new byte[32];
        new SecureRandom().nextBytes(passwordBytes);
        String password = Base64.getUrlEncoder().withoutPadding().encodeToString(passwordBytes);
        char[] passwordChars = password.toCharArray();
        Path truststorePath = Files.createTempFile("tomato-kafka-aiven-", ".p12");

        try {
            try {
                Files.setPosixFilePermissions(truststorePath,
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) {
                // The platform does not expose POSIX file permissions.
            }

            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
            Collection<? extends Certificate> certificates;
            try (InputStream input = Files.newInputStream(caFile)) {
                certificates = certificateFactory.generateCertificates(input);
            }
            if (certificates.isEmpty()) {
                throw new GeneralSecurityException("The configured Aiven CA file contains no certificates.");
            }

            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            keyStore.load(null, passwordChars);
            int index = 0;
            for (Certificate certificate : certificates) {
                keyStore.setCertificateEntry("aiven-ca-" + index++, certificate);
            }
            try (OutputStream output = Files.newOutputStream(truststorePath)) {
                keyStore.store(output, passwordChars);
            }
            truststorePath.toFile().deleteOnExit();
            return new Truststore(truststorePath.toAbsolutePath().toString(), password);
        } catch (IOException | GeneralSecurityException e) {
            try {
                Files.deleteIfExists(truststorePath);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    private record Truststore(String location, String password) {
    }
}
