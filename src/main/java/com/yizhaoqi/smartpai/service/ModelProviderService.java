package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.ai.AiChatRequest;
import com.yizhaoqi.smartpai.client.ai.AiClient;
import com.yizhaoqi.smartpai.client.ai.AiClientFactory;
import com.yizhaoqi.smartpai.client.ai.AiStreamEvent;
import com.yizhaoqi.smartpai.client.ai.GenerationParams;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.Agent;
import com.yizhaoqi.smartpai.model.ModelProvider;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.AgentRepository;
import com.yizhaoqi.smartpai.repository.ModelProviderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ModelProviderService {

    private static final Logger logger = LoggerFactory.getLogger(ModelProviderService.class);

    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(30);

    private final ModelProviderRepository modelProviderRepository;
    private final AgentRepository agentRepository;
    private final CryptoService cryptoService;
    private final AiClientFactory aiClientFactory;
    private final ObjectMapper objectMapper;

    public ModelProviderService(ModelProviderRepository modelProviderRepository,
                                AgentRepository agentRepository,
                                CryptoService cryptoService,
                                AiClientFactory aiClientFactory,
                                ObjectMapper objectMapper) {
        this.modelProviderRepository = modelProviderRepository;
        this.agentRepository = agentRepository;
        this.cryptoService = cryptoService;
        this.aiClientFactory = aiClientFactory;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listProviders(User user) {
        return modelProviderRepository.findByUserIdOrScope(user.getId(), ModelProvider.Scope.SYSTEM)
                .stream()
                .filter(provider -> canRead(user, provider))
                .sorted(Comparator.comparing(ModelProvider::getScope).thenComparing(ModelProvider::getId))
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getProvider(User user, Long id) {
        return toResponse(resolveReadableProvider(user, id));
    }

    @Transactional
    public Map<String, Object> createProvider(User user, ProviderRequest request) {
        requireText(request.name(), "Provider name cannot be empty");
        requireText(request.protocol(), "Provider protocol cannot be empty");
        requireText(request.baseUrl(), "Provider baseUrl cannot be empty");
        requireText(request.apiKey(), "Provider apiKey cannot be empty");

        ModelProvider provider = new ModelProvider();
        ModelProvider.Scope scope = parseScope(request.scope(), ModelProvider.Scope.USER);
        if (scope == ModelProvider.Scope.SYSTEM && !isAdmin(user)) {
            throw new CustomException("Only admins can create system providers", HttpStatus.FORBIDDEN);
        }

        provider.setScope(scope);
        provider.setUserId(scope == ModelProvider.Scope.SYSTEM ? null : user.getId());
        provider.setName(request.name().trim());
        provider.setProtocol(parseProtocol(request.protocol()));
        provider.setBaseUrl(request.baseUrl().trim());
        provider.setModels(writeJson(request.models()));
        provider.setEnabled(request.enabled() == null || request.enabled());
        setEncryptedApiKey(provider, request.apiKey());

        return toResponse(modelProviderRepository.save(provider));
    }

    @Transactional
    public Map<String, Object> updateProvider(User user, Long id, ProviderRequest request) {
        ModelProvider provider = resolveWritableProvider(user, id);

        if (request.scope() != null) {
            ModelProvider.Scope scope = parseScope(request.scope(), provider.getScope());
            if (scope != provider.getScope()) {
                if (!isAdmin(user)) {
                    throw new CustomException("Only admins can change provider scope", HttpStatus.FORBIDDEN);
                }
                provider.setScope(scope);
                provider.setUserId(scope == ModelProvider.Scope.SYSTEM ? null : user.getId());
            }
        }
        if (request.name() != null) {
            requireText(request.name(), "Provider name cannot be empty");
            provider.setName(request.name().trim());
        }
        if (request.protocol() != null) {
            provider.setProtocol(parseProtocol(request.protocol()));
        }
        if (request.baseUrl() != null) {
            requireText(request.baseUrl(), "Provider baseUrl cannot be empty");
            provider.setBaseUrl(request.baseUrl().trim());
        }
        if (request.models() != null) {
            provider.setModels(writeJson(request.models()));
        }
        if (request.enabled() != null) {
            provider.setEnabled(request.enabled());
        }
        if (request.apiKey() != null && !request.apiKey().isBlank()) {
            setEncryptedApiKey(provider, request.apiKey());
        }

        ModelProvider saved = modelProviderRepository.save(provider);
        aiClientFactory.evict(saved.getId());
        return toResponse(saved);
    }

    @Transactional
    public void deleteProvider(User user, Long id) {
        ModelProvider provider = resolveWritableProvider(user, id);
        List<Agent> agents = agentRepository.findByProviderId(provider.getId());
        if (!agents.isEmpty()) {
            throw new CustomException("Provider is referenced by agents and cannot be deleted", HttpStatus.BAD_REQUEST);
        }

        modelProviderRepository.delete(provider);
        aiClientFactory.evict(provider.getId());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> testProvider(User user, Long id) {
        ModelProvider provider = resolveReadableProvider(user, id);
        String modelName = firstModelName(provider);
        if (modelName == null || modelName.isBlank()) {
            throw new CustomException("Provider must define at least one model before testing", HttpStatus.BAD_REQUEST);
        }

        long startedAt = System.nanoTime();
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            AiClient client = createClient(provider);
            List<Map<String, Object>> messages = List.of(Map.of(
                    "role", "user",
                    "content", "ping"
            ));
            AiChatRequest request = new AiChatRequest(
                    modelName,
                    messages,
                    List.of(),
                    new GenerationParams(0.0, null, 8),
                    true
            );

            List<AiStreamEvent> events = client.streamChat(request)
                    .takeUntil(event -> event instanceof AiStreamEvent.StreamCompleted
                            || event instanceof AiStreamEvent.StreamError)
                    .collectList()
                    .block(TEST_TIMEOUT);

            AiStreamEvent.StreamError streamError = events == null ? null : events.stream()
                    .filter(AiStreamEvent.StreamError.class::isInstance)
                    .map(AiStreamEvent.StreamError.class::cast)
                    .findFirst()
                    .orElse(null);

            result.put("success", streamError == null);
            if (streamError != null) {
                result.put("message", streamError.error().getMessage());
            }
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", e.getMessage());
        }

        result.put("latencyMs", Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
        result.put("models", modelNames(provider));
        return result;
    }

    public AiClient createClient(ModelProvider provider) {
        String apiKey;
        try {
            apiKey = cryptoService.decrypt(provider.getApiKeyEncrypted(), provider.getApiKeyIv());
        } catch (Exception e) {
            logger.warn("Failed to decrypt API key for provider {}, attempting raw value fallback", provider.getName(), e);
            apiKey = provider.getApiKeyEncrypted();
        }
        return aiClientFactory.getClient(provider.getId(), provider.getProtocol().name(), provider.getBaseUrl(), apiKey);
    }

    @Transactional(readOnly = true)
    public ModelProvider resolveReadableProvider(User user, Long id) {
        ModelProvider provider = modelProviderRepository.findById(id)
                .orElseThrow(() -> new CustomException("Provider not found", HttpStatus.NOT_FOUND));
        if (!canRead(user, provider)) {
            throw new CustomException("No permission to access provider", HttpStatus.FORBIDDEN);
        }
        return provider;
    }

    private ModelProvider resolveWritableProvider(User user, Long id) {
        ModelProvider provider = modelProviderRepository.findById(id)
                .orElseThrow(() -> new CustomException("Provider not found", HttpStatus.NOT_FOUND));
        if (provider.getScope() == ModelProvider.Scope.SYSTEM) {
            if (!isAdmin(user)) {
                throw new CustomException("Only admins can modify system providers", HttpStatus.FORBIDDEN);
            }
            return provider;
        }
        if (!isAdmin(user) && !user.getId().equals(provider.getUserId())) {
            throw new CustomException("No permission to modify provider", HttpStatus.FORBIDDEN);
        }
        return provider;
    }

    private boolean canRead(User user, ModelProvider provider) {
        return provider.getScope() == ModelProvider.Scope.SYSTEM
                || isAdmin(user)
                || user.getId().equals(provider.getUserId());
    }

    private boolean isAdmin(User user) {
        return user.getRole() == User.Role.ADMIN;
    }

    private void setEncryptedApiKey(ModelProvider provider, String apiKey) {
        CryptoService.EncryptedValue encryptedValue = cryptoService.encrypt(apiKey.trim());
        provider.setApiKeyEncrypted(encryptedValue.ciphertext());
        provider.setApiKeyIv(encryptedValue.iv());
    }

    private Map<String, Object> toResponse(ModelProvider provider) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", provider.getId());
        response.put("userId", provider.getUserId());
        response.put("name", provider.getName());
        response.put("scope", provider.getScope().name());
        response.put("protocol", provider.getProtocol().name());
        response.put("baseUrl", provider.getBaseUrl());
        response.put("apiKeyMasked", provider.getApiKeyEncrypted() == null ? null : "***");
        response.put("models", readJson(provider.getModels(), Object.class, List.of()));
        response.put("enabled", provider.getEnabled());
        response.put("createdAt", provider.getCreatedAt());
        response.put("updatedAt", provider.getUpdatedAt());
        return response;
    }

    private String firstModelName(ModelProvider provider) {
        List<String> names = modelNames(provider);
        return names.isEmpty() ? null : names.get(0);
    }

    private List<String> modelNames(ModelProvider provider) {
        Object models = readJson(provider.getModels(), Object.class, List.of());
        List<String> names = new ArrayList<>();
        if (models instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object name = map.get("name");
                    if (name != null && !name.toString().isBlank()) {
                        names.add(name.toString());
                    }
                } else if (item != null && !item.toString().isBlank()) {
                    names.add(item.toString());
                }
            }
        }
        return names;
    }

    private String writeJson(Object value) {
        if (value == null) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new CustomException("Invalid JSON value", HttpStatus.BAD_REQUEST);
        }
    }

    private <T> T readJson(String value, Class<T> targetType, T fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return objectMapper.readValue(value, targetType);
        } catch (JsonProcessingException e) {
            return fallback;
        }
    }

    private ModelProvider.Protocol parseProtocol(String value) {
        try {
            return ModelProvider.Protocol.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            throw new CustomException("Unsupported provider protocol: " + value, HttpStatus.BAD_REQUEST);
        }
    }

    private ModelProvider.Scope parseScope(String value, ModelProvider.Scope fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return ModelProvider.Scope.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            throw new CustomException("Unsupported provider scope: " + value, HttpStatus.BAD_REQUEST);
        }
    }

    private void requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new CustomException(message, HttpStatus.BAD_REQUEST);
        }
    }

    public record ProviderRequest(
            String name,
            String protocol,
            String baseUrl,
            String apiKey,
            Object models,
            Boolean enabled,
            String scope
    ) {
    }
}
