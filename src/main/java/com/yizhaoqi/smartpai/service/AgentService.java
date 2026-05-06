package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.ai.AiClient;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.Agent;
import com.yizhaoqi.smartpai.model.ModelProvider;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.AgentRepository;
import com.yizhaoqi.smartpai.repository.ConversationMessageRepository;
import com.yizhaoqi.smartpai.repository.ConversationRepository;
import com.yizhaoqi.smartpai.repository.ModelProviderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
public class AgentService {

    private final AgentRepository agentRepository;
    private final ModelProviderRepository modelProviderRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final ModelProviderService modelProviderService;
    private final ObjectMapper objectMapper;

    public AgentService(AgentRepository agentRepository,
                        ModelProviderRepository modelProviderRepository,
                        ConversationRepository conversationRepository,
                        ConversationMessageRepository conversationMessageRepository,
                        ModelProviderService modelProviderService,
                        ObjectMapper objectMapper) {
        this.agentRepository = agentRepository;
        this.modelProviderRepository = modelProviderRepository;
        this.conversationRepository = conversationRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.modelProviderService = modelProviderService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAgents(User user) {
        return agentRepository.findByUserIdOrScope(user.getId(), Agent.Scope.SYSTEM)
                .stream()
                .filter(agent -> canRead(user, agent))
                .sorted(Comparator.comparing(Agent::getScope)
                        .thenComparing(agent -> Optional.ofNullable(agent.getSortOrder()).orElse(0))
                        .thenComparing(Agent::getId))
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAgent(User user, Long id) {
        return toResponse(resolveReadableAgent(user, id));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getDefaultAgent(User user) {
        Agent agent = resolveDefaultAgent(user);
        return agent == null ? null : toResponse(agent);
    }

    @Transactional
    public Map<String, Object> createAgent(User user, AgentRequest request) {
        requireText(request.name(), "Agent name cannot be empty");
        requireText(request.modelName(), "Agent modelName cannot be empty");
        if (request.providerId() == null) {
            throw new CustomException("Agent providerId cannot be empty", HttpStatus.BAD_REQUEST);
        }

        Agent.Scope scope = parseScope(request.scope(), Agent.Scope.USER);
        if (scope == Agent.Scope.SYSTEM && !isAdmin(user)) {
            throw new CustomException("Only admins can create system agents", HttpStatus.FORBIDDEN);
        }

        ModelProvider provider = modelProviderService.resolveReadableProvider(user, request.providerId());
        if (scope == Agent.Scope.SYSTEM && provider.getScope() != ModelProvider.Scope.SYSTEM) {
            throw new CustomException("System agents must use a system provider", HttpStatus.BAD_REQUEST);
        }

        Agent agent = new Agent();
        agent.setScope(scope);
        agent.setUserId(scope == Agent.Scope.SYSTEM ? null : user.getId());
        applyCreateRequest(agent, request);
        agent.setIsDefault(false);

        Agent saved = agentRepository.save(agent);
        if (Boolean.TRUE.equals(request.isDefault())) {
            saved = setDefaultInternal(user, saved);
        }
        return toResponse(saved);
    }

    @Transactional
    public Map<String, Object> updateAgent(User user, Long id, AgentRequest request) {
        Agent agent = resolveWritableAgent(user, id);

        if (request.scope() != null) {
            Agent.Scope scope = parseScope(request.scope(), agent.getScope());
            if (scope != agent.getScope()) {
                if (!isAdmin(user)) {
                    throw new CustomException("Only admins can change agent scope", HttpStatus.FORBIDDEN);
                }
                agent.setScope(scope);
                agent.setUserId(scope == Agent.Scope.SYSTEM ? null : user.getId());
            }
        }

        if (request.providerId() != null) {
            ModelProvider provider = modelProviderService.resolveReadableProvider(user, request.providerId());
            if (agent.getScope() == Agent.Scope.SYSTEM && provider.getScope() != ModelProvider.Scope.SYSTEM) {
                throw new CustomException("System agents must use a system provider", HttpStatus.BAD_REQUEST);
            }
            agent.setProviderId(request.providerId());
        }
        applyUpdateRequest(agent, request);

        Agent saved = agentRepository.save(agent);
        if (Boolean.TRUE.equals(request.isDefault())) {
            saved = setDefaultInternal(user, saved);
        } else if (Boolean.FALSE.equals(request.isDefault())) {
            saved.setIsDefault(false);
            saved = agentRepository.save(saved);
        }
        return toResponse(saved);
    }

    @Transactional
    public void deleteAgent(User user, Long id) {
        Agent agent = resolveWritableAgent(user, id);
        if (agent.getScope() == Agent.Scope.SYSTEM) {
            throw new CustomException("System agents cannot be deleted", HttpStatus.BAD_REQUEST);
        }

        conversationMessageRepository.deleteByAgentId(agent.getId());
        conversationRepository.deleteByAgentId(agent.getId());
        agentRepository.delete(agent);
    }

    @Transactional
    public Map<String, Object> duplicateAgent(User user, Long id, DuplicateAgentRequest request) {
        Agent source = resolveReadableAgent(user, id);
        Agent copy = new Agent();
        copy.setUserId(user.getId());
        copy.setScope(Agent.Scope.USER);
        copy.setName(request != null && hasText(request.name()) ? request.name().trim() : source.getName() + " Copy");
        copy.setIcon(source.getIcon());
        copy.setDescription(source.getDescription());
        copy.setProviderId(source.getProviderId());
        copy.setModelName(source.getModelName());
        copy.setSystemPrompt(source.getSystemPrompt());
        copy.setTemperature(source.getTemperature());
        copy.setTopP(source.getTopP());
        copy.setMaxTokens(source.getMaxTokens());
        copy.setEnabledTools(source.getEnabledTools());
        copy.setToolConfig(source.getToolConfig());
        copy.setIsDefault(false);
        copy.setSortOrder(source.getSortOrder());
        copy.setEnabled(source.getEnabled());
        return toResponse(agentRepository.save(copy));
    }

    @Transactional
    public Map<String, Object> setDefaultAgent(User user, Long id) {
        Agent agent = resolveReadableAgent(user, id);
        return toResponse(setDefaultInternal(user, agent));
    }

    @Transactional(readOnly = true)
    public ResolvedAgent resolveAgent(User user, Long agentId) {
        Agent agent = null;
        if (agentId != null) {
            agent = agentRepository.findById(agentId)
                    .filter(a -> canRead(user, a))
                    .orElse(null);
        }
        if (agent == null) {
            agent = resolveDefaultAgent(user);
        }
        if (agent == null) {
            throw new CustomException("No available agent", HttpStatus.NOT_FOUND);
        }
        if (!Boolean.TRUE.equals(agent.getEnabled())) {
            throw new CustomException("Agent is disabled", HttpStatus.BAD_REQUEST);
        }
        ModelProvider provider = modelProviderService.resolveReadableProvider(user, agent.getProviderId());
        if (!Boolean.TRUE.equals(provider.getEnabled())) {
            throw new CustomException("Model provider is disabled", HttpStatus.BAD_REQUEST);
        }
        AiClient client = modelProviderService.createClient(provider);
        return new ResolvedAgent(agent, provider, client);
    }

    @Transactional(readOnly = true)
    public Agent resolveReadableAgent(User user, Long id) {
        Agent agent = agentRepository.findById(id)
                .orElseThrow(() -> new CustomException("Agent not found", HttpStatus.NOT_FOUND));
        if (!canRead(user, agent)) {
            throw new CustomException("No permission to access agent", HttpStatus.FORBIDDEN);
        }
        return agent;
    }

    private Agent resolveWritableAgent(User user, Long id) {
        Agent agent = agentRepository.findById(id)
                .orElseThrow(() -> new CustomException("Agent not found", HttpStatus.NOT_FOUND));
        if (agent.getScope() == Agent.Scope.SYSTEM) {
            if (!isAdmin(user)) {
                throw new CustomException("Only admins can modify system agents", HttpStatus.FORBIDDEN);
            }
            return agent;
        }
        if (!user.getId().equals(agent.getUserId())) {
            throw new CustomException("No permission to modify agent", HttpStatus.FORBIDDEN);
        }
        return agent;
    }

    private Agent resolveDefaultAgent(User user) {
        Optional<Agent> userDefault = agentRepository.findByUserIdAndIsDefaultTrue(user.getId())
                .filter(agent -> Boolean.TRUE.equals(agent.getEnabled()));
        if (userDefault.isPresent()) {
            return userDefault.get();
        }

        Optional<Agent> systemDefault = agentRepository.findByScopeAndIsDefaultTrue(Agent.Scope.SYSTEM)
                .filter(agent -> Boolean.TRUE.equals(agent.getEnabled()));
        if (systemDefault.isPresent()) {
            return systemDefault.get();
        }

        return agentRepository.findByScopeAndEnabledTrue(Agent.Scope.SYSTEM)
                .stream()
                .min(Comparator.comparing(agent -> Optional.ofNullable(agent.getSortOrder()).orElse(0)))
                .orElse(null);
    }

    private Agent setDefaultInternal(User user, Agent agent) {
        if (agent.getScope() == Agent.Scope.SYSTEM) {
            if (!Boolean.TRUE.equals(agent.getIsDefault())) {
                throw new CustomException("Only the system default agent can be selected directly", HttpStatus.BAD_REQUEST);
            }
            clearUserDefaults(user.getId());
            return agent;
        }
        if (!user.getId().equals(agent.getUserId())) {
            throw new CustomException("No permission to set this agent as default", HttpStatus.FORBIDDEN);
        }

        clearUserDefaults(user.getId());
        agent.setIsDefault(true);
        return agentRepository.save(agent);
    }

    private void clearUserDefaults(Long userId) {
        for (Agent defaultAgent : agentRepository.findAllByUserIdAndIsDefaultTrue(userId)) {
            defaultAgent.setIsDefault(false);
            agentRepository.save(defaultAgent);
        }
    }

    private boolean canRead(User user, Agent agent) {
        return agent.getScope() == Agent.Scope.SYSTEM || user.getId().equals(agent.getUserId());
    }

    private boolean isAdmin(User user) {
        return user.getRole() == User.Role.ADMIN;
    }

    private void applyCreateRequest(Agent agent, AgentRequest request) {
        agent.setName(request.name().trim());
        agent.setIcon(hasText(request.icon()) ? request.icon().trim() : "robot");
        agent.setDescription(request.description());
        agent.setProviderId(request.providerId());
        agent.setModelName(request.modelName().trim());
        agent.setSystemPrompt(request.systemPrompt());
        agent.setTemperature(request.temperature() == null ? 0.7 : request.temperature());
        agent.setTopP(request.topP() == null ? 0.9 : request.topP());
        agent.setMaxTokens(request.maxTokens() == null ? 4096 : request.maxTokens());
        agent.setEnabledTools(writeJson(request.enabledTools(), "[]"));
        agent.setToolConfig(writeJson(request.toolConfig(), "{}"));
        agent.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        agent.setEnabled(request.enabled() == null || request.enabled());
    }

    private void applyUpdateRequest(Agent agent, AgentRequest request) {
        if (request.name() != null) {
            requireText(request.name(), "Agent name cannot be empty");
            agent.setName(request.name().trim());
        }
        if (request.icon() != null) {
            agent.setIcon(hasText(request.icon()) ? request.icon().trim() : "robot");
        }
        if (request.description() != null) {
            agent.setDescription(request.description());
        }
        if (request.modelName() != null) {
            requireText(request.modelName(), "Agent modelName cannot be empty");
            agent.setModelName(request.modelName().trim());
        }
        if (request.systemPrompt() != null) {
            agent.setSystemPrompt(request.systemPrompt());
        }
        if (request.temperature() != null) {
            agent.setTemperature(request.temperature());
        }
        if (request.topP() != null) {
            agent.setTopP(request.topP());
        }
        if (request.maxTokens() != null) {
            agent.setMaxTokens(request.maxTokens());
        }
        if (request.enabledTools() != null) {
            agent.setEnabledTools(writeJson(request.enabledTools(), "[]"));
        }
        if (request.toolConfig() != null) {
            agent.setToolConfig(writeJson(request.toolConfig(), "{}"));
        }
        if (request.sortOrder() != null) {
            agent.setSortOrder(request.sortOrder());
        }
        if (request.enabled() != null) {
            agent.setEnabled(request.enabled());
        }
    }

    private Map<String, Object> toResponse(Agent agent) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", agent.getId());
        response.put("userId", agent.getUserId());
        response.put("name", agent.getName());
        response.put("scope", agent.getScope().name());
        response.put("icon", agent.getIcon());
        response.put("description", agent.getDescription());
        response.put("providerId", agent.getProviderId());
        response.put("providerName", providerName(agent.getProviderId()));
        response.put("modelName", agent.getModelName());
        response.put("systemPrompt", agent.getSystemPrompt());
        response.put("temperature", agent.getTemperature());
        response.put("topP", agent.getTopP());
        response.put("maxTokens", agent.getMaxTokens());
        response.put("enabledTools", readJson(agent.getEnabledTools(), List.of()));
        response.put("toolConfig", readJson(agent.getToolConfig(), Map.of()));
        response.put("isDefault", agent.getIsDefault());
        response.put("sortOrder", agent.getSortOrder());
        response.put("enabled", agent.getEnabled());
        response.put("createdAt", agent.getCreatedAt());
        response.put("updatedAt", agent.getUpdatedAt());
        return response;
    }

    private String providerName(Long providerId) {
        if (providerId == null) {
            return null;
        }
        return modelProviderRepository.findById(providerId)
                .map(ModelProvider::getName)
                .orElse(null);
    }

    private String writeJson(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new CustomException("Invalid JSON value", HttpStatus.BAD_REQUEST);
        }
    }

    private Object readJson(String value, Object fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return objectMapper.readValue(value, Object.class);
        } catch (JsonProcessingException e) {
            return fallback;
        }
    }

    private Agent.Scope parseScope(String value, Agent.Scope fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Agent.Scope.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            throw new CustomException("Unsupported agent scope: " + value, HttpStatus.BAD_REQUEST);
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void requireText(String value, String message) {
        if (!hasText(value)) {
            throw new CustomException(message, HttpStatus.BAD_REQUEST);
        }
    }

    public record AgentRequest(
            String name,
            String icon,
            String description,
            Long providerId,
            String modelName,
            String systemPrompt,
            Double temperature,
            Double topP,
            Integer maxTokens,
            Object enabledTools,
            Object toolConfig,
            Boolean isDefault,
            Integer sortOrder,
            Boolean enabled,
            String scope
    ) {
    }

    public record DuplicateAgentRequest(String name) {
    }

    public record ResolvedAgent(Agent agent, ModelProvider provider, AiClient client) {
    }
}
