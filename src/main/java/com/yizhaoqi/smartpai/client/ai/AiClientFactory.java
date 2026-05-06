package com.yizhaoqi.smartpai.client.ai;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Creates and caches AI clients by provider configuration.
 */
@Component
public class AiClientFactory {

    private final Map<ClientCacheKey, AiClient> clients = new ConcurrentHashMap<>();
    private final Map<Long, ClientCacheKey> providerKeys = new ConcurrentHashMap<>();

    public AiClient getClient(String protocol, String baseUrl, String apiKey) {
        ClientCacheKey key = ClientCacheKey.forConfig(null, protocol, baseUrl, apiKey);
        return clients.computeIfAbsent(key, this::createClient);
    }

    public AiClient getClient(Long providerId, String protocol, String baseUrl, String apiKey) {
        ClientCacheKey key = ClientCacheKey.forConfig(providerId, protocol, baseUrl, apiKey);
        if (providerId != null) {
            providerKeys.put(providerId, key);
        }
        return clients.computeIfAbsent(key, this::createClient);
    }

    public void evict(Long providerId) {
        if (providerId == null) {
            return;
        }
        ClientCacheKey key = providerKeys.remove(providerId);
        if (key != null) {
            clients.remove(key);
        }
    }

    public void clear() {
        providerKeys.clear();
        clients.clear();
    }

    private AiClient createClient(ClientCacheKey key) {
        String protocol = key.protocol().toUpperCase(Locale.ROOT);
        return switch (protocol) {
            case "OPENAI" -> new OpenAiClient(key.baseUrl(), key.apiKey());
            case "ANTHROPIC" -> new AnthropicClient(key.baseUrl(), key.apiKey());
            default -> throw new IllegalArgumentException("Unsupported AI protocol: " + key.protocol());
        };
    }

    private record ClientCacheKey(Long providerId, String protocol, String baseUrl, String apiKey, String apiKeyHash) {

        private static ClientCacheKey forConfig(Long providerId, String protocol, String baseUrl, String apiKey) {
            if (protocol == null || protocol.isBlank()) {
                throw new IllegalArgumentException("AI protocol must not be blank");
            }
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new IllegalArgumentException("AI baseUrl must not be blank");
            }
            return new ClientCacheKey(
                    providerId,
                    protocol.trim().toUpperCase(Locale.ROOT),
                    baseUrl.trim(),
                    apiKey,
                    sha256(apiKey == null ? "" : apiKey)
            );
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof ClientCacheKey other)) {
                return false;
            }
            if (providerId != null || other.providerId != null) {
                return providerId != null && providerId.equals(other.providerId);
            }
            return protocol.equals(other.protocol)
                    && baseUrl.equals(other.baseUrl)
                    && apiKeyHash.equals(other.apiKeyHash);
        }

        @Override
        public int hashCode() {
            if (providerId != null) {
                return providerId.hashCode();
            }
            int result = protocol.hashCode();
            result = 31 * result + baseUrl.hashCode();
            result = 31 * result + apiKeyHash.hashCode();
            return result;
        }

        private static String sha256(String value) {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
                StringBuilder builder = new StringBuilder(hash.length * 2);
                for (byte b : hash) {
                    builder.append(String.format("%02x", b));
                }
                return builder.toString();
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 is not available", e);
            }
        }
    }
}
