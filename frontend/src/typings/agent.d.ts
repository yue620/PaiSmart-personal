declare namespace Api {
  namespace Agent {
    type ProviderProtocol = 'OPENAI' | 'ANTHROPIC';
    type Scope = 'SYSTEM' | 'USER';

    interface ProviderModel {
      name: string;
      displayName?: string;
      supportsTools?: boolean;
      supportsStreaming?: boolean;
      maxContextTokens?: number;
    }

    interface ModelProvider {
      id: number;
      userId?: number | null;
      name: string;
      scope: Scope;
      protocol: ProviderProtocol;
      baseUrl: string;
      apiKeyMasked?: string;
      models: ProviderModel[];
      enabled: boolean;
      createdAt?: string;
      updatedAt?: string;
    }

    interface ModelProviderPayload {
      name?: string;
      scope?: Scope;
      protocol?: ProviderProtocol;
      baseUrl?: string;
      apiKey?: string;
      models?: ProviderModel[];
      enabled?: boolean;
    }

    interface Item {
      id: number;
      userId?: number | null;
      name: string;
      scope: Scope;
      icon?: string;
      description?: string;
      providerId: number;
      providerName?: string;
      modelName: string;
      systemPrompt?: string;
      temperature?: number;
      topP?: number;
      maxTokens?: number;
      enabledTools: string[];
      toolConfig?: Record<string, any>;
      isDefault: boolean;
      sortOrder?: number;
      enabled: boolean;
      createdAt?: string;
      updatedAt?: string;
    }

    interface Payload {
      name?: string;
      scope?: Scope;
      icon?: string;
      description?: string;
      providerId?: number;
      modelName?: string;
      systemPrompt?: string;
      temperature?: number;
      topP?: number;
      maxTokens?: number;
      enabledTools?: string[];
      toolConfig?: Record<string, any>;
      isDefault?: boolean;
      sortOrder?: number;
      enabled?: boolean;
    }

    interface Tool {
      name: string;
      displayName: string;
      description: string;
      parameters?: Record<string, any>;
      configSchema?: Record<string, any>;
    }

    interface ToolCallEvent {
      toolCallId: string;
      toolName: string;
      displayName?: string;
      arguments?: any;
      result?: string;
      status: 'pending' | 'success' | 'error' | 'permission_denied';
      durationMs?: number;
    }

    interface ProviderTestResult {
      success: boolean;
      latencyMs: number;
      models?: string[];
      message?: string;
    }
  }
}
