package com.yizhaoqi.smartpai.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.model.Agent;
import com.yizhaoqi.smartpai.model.ModelProvider;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.AgentRepository;
import com.yizhaoqi.smartpai.repository.ModelProviderRepository;
import com.yizhaoqi.smartpai.repository.UserRepository;
import com.yizhaoqi.smartpai.service.CryptoService;
import com.yizhaoqi.smartpai.utils.PasswordUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 管理员账号初始化器
 * 在应用启动时自动创建管理员账号（如果不存在）
 */
@Component
@Order(1) // 设置优先级，确保在其他初始化器之前运行
public class AdminUserInitializer implements CommandLineRunner {
    private static final Logger logger = LoggerFactory.getLogger(AdminUserInitializer.class);
    private static final String SYSTEM_PROVIDER_NAME = "System DeepSeek";
    private static final String SYSTEM_AGENT_NAME = "Knowledge Assistant";

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ModelProviderRepository modelProviderRepository;

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private CryptoService cryptoService;

    @Autowired
    private AiProperties aiProperties;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${admin.username:admin}")
    private String adminUsername;

    @Value("${admin.password:admin123}")
    private String adminPassword;

    @Value("${admin.primary-org:default}")
    private String adminPrimaryOrg;

    @Value("${admin.org-tags:default,admin}")
    private String adminOrgTags;

    @Value("${deepseek.api.url:}")
    private String deepseekApiUrl;

    @Value("${deepseek.api.key:}")
    private String deepseekApiKey;

    @Value("${deepseek.api.model:deepseek-chat}")
    private String deepseekModel;

    @Override
    public void run(String... args) throws Exception {
        logger.info("检查管理员账号是否存在: {}", adminUsername);
        Optional<User> existingAdmin = userRepository.findByUsername(adminUsername);

        try {
            if (existingAdmin.isPresent()) {
                logger.info("管理员账号 '{}' 已存在，跳过创建步骤", adminUsername);
            } else {
                logger.info("开始创建管理员账号: {}", adminUsername);
                User adminUser = new User();
                adminUser.setUsername(adminUsername);
                adminUser.setPassword(PasswordUtil.encode(adminPassword));
                adminUser.setRole(User.Role.ADMIN);
                adminUser.setPrimaryOrg(adminPrimaryOrg);
                adminUser.setOrgTags(adminOrgTags);

                userRepository.save(adminUser);
                logger.info("管理员账号 '{}' 创建成功", adminUsername);
            }

            ModelProvider systemProvider = ensureSystemProvider();
            ensureSystemDefaultAgent(systemProvider);
        } catch (Exception e) {
            logger.error("系统初始化失败: {}", e.getMessage(), e);
            throw new RuntimeException("无法完成系统初始化", e);
        }
    }

    private ModelProvider ensureSystemProvider() {
        Optional<ModelProvider> existingProvider = modelProviderRepository.findByScopeAndName(
                ModelProvider.Scope.SYSTEM,
                SYSTEM_PROVIDER_NAME
        );
        if (existingProvider.isPresent()) {
            logger.info("系统模型提供商 '{}' 已存在，跳过创建步骤", SYSTEM_PROVIDER_NAME);
            return existingProvider.get();
        }

        if (deepseekApiUrl == null || deepseekApiUrl.isBlank()) {
            throw new IllegalStateException("deepseek.api.url must be configured before creating system provider");
        }

        ModelProvider provider = new ModelProvider();
        provider.setScope(ModelProvider.Scope.SYSTEM);
        provider.setUserId(null);
        provider.setName(SYSTEM_PROVIDER_NAME);
        provider.setProtocol(ModelProvider.Protocol.OPENAI);
        provider.setBaseUrl(deepseekApiUrl.trim());
        provider.setModels(writeJson(List.of(defaultModelDefinition())));
        provider.setEnabled(true);

        CryptoService.EncryptedValue encryptedValue = cryptoService.encrypt(deepseekApiKey == null ? "" : deepseekApiKey.trim());
        provider.setApiKeyEncrypted(encryptedValue.ciphertext());
        provider.setApiKeyIv(encryptedValue.iv());

        ModelProvider saved = modelProviderRepository.save(provider);
        logger.info("系统模型提供商 '{}' 创建成功", SYSTEM_PROVIDER_NAME);
        return saved;
    }

    private void ensureSystemDefaultAgent(ModelProvider provider) {
        Optional<Agent> existingDefault = agentRepository.findByScopeAndIsDefaultTrue(Agent.Scope.SYSTEM);
        if (existingDefault.isPresent()) {
            logger.info("系统默认 Agent '{}' 已存在，跳过创建步骤", existingDefault.get().getName());
            return;
        }

        Agent agent = agentRepository.findByScopeAndName(Agent.Scope.SYSTEM, SYSTEM_AGENT_NAME)
                .orElseGet(Agent::new);
        agent.setScope(Agent.Scope.SYSTEM);
        agent.setUserId(null);
        agent.setName(SYSTEM_AGENT_NAME);
        agent.setIcon("book-open");
        agent.setDescription("Default knowledge base assistant");
        agent.setProviderId(provider.getId());
        agent.setModelName(deepseekModel);
        agent.setSystemPrompt(aiProperties.getPrompt().getRules());
        agent.setTemperature(aiProperties.getGeneration().getTemperature());
        agent.setTopP(aiProperties.getGeneration().getTopP());
        agent.setMaxTokens(aiProperties.getGeneration().getMaxTokens());
        agent.setEnabledTools(writeJson(List.of("knowledge_search")));
        agent.setToolConfig(writeJson(Map.of("knowledge_search", Map.of("topK", 5))));
        agent.setIsDefault(true);
        agent.setSortOrder(0);
        agent.setEnabled(true);

        agentRepository.save(agent);
        logger.info("系统默认 Agent '{}' 创建成功", SYSTEM_AGENT_NAME);
    }

    private Map<String, Object> defaultModelDefinition() {
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("name", deepseekModel);
        model.put("displayName", deepseekModel);
        model.put("supportsTools", true);
        model.put("supportsStreaming", true);
        model.put("maxContextTokens", 128000);
        return model;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize initializer JSON", e);
        }
    }
} 
