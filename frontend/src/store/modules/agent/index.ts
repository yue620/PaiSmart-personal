export const useAgentStore = defineStore(SetupStoreId.Agent, () => {
  const agents = ref<Api.Agent.Item[]>([]);
  const providers = ref<Api.Agent.ModelProvider[]>([]);
  const tools = ref<Api.Agent.Tool[]>([]);
  const currentAgentId = ref<number | null>(null);
  const loading = ref(false);

  const currentAgent = computed(() => {
    return agents.value.find(agent => agent.id === currentAgentId.value) || agents.value.find(agent => agent.isDefault) || null;
  });

  async function loadAgents() {
    loading.value = true;
    const { error, data } = await request<Api.Agent.Item[]>({ url: 'agents' });
    if (!error && data) {
      agents.value = data;
      if (!currentAgentId.value) {
        currentAgentId.value = data.find(agent => agent.isDefault)?.id || data[0]?.id || null;
      }
    }
    loading.value = false;
  }

  async function loadProviders() {
    const { error, data } = await request<Api.Agent.ModelProvider[]>({ url: 'model-providers' });
    if (!error && data) providers.value = data;
  }

  async function loadTools() {
    const { error, data } = await request<Api.Agent.Tool[]>({ url: 'tools' });
    if (!error && data) tools.value = data;
  }

  async function loadAll() {
    await Promise.all([loadProviders(), loadTools(), loadAgents()]);
  }

  function setCurrentAgent(id: number | null) {
    currentAgentId.value = id;
  }

  async function createAgent(payload: Api.Agent.Payload) {
    const { error, data } = await request<Api.Agent.Item>({ url: 'agents', method: 'post', data: payload });
    if (!error && data) {
      agents.value.unshift(data);
      currentAgentId.value = data.id;
    }
    return { error, data };
  }

  async function updateAgent(id: number, payload: Api.Agent.Payload) {
    const { error, data } = await request<Api.Agent.Item>({ url: `agents/${id}`, method: 'put', data: payload });
    if (!error && data) {
      const index = agents.value.findIndex(agent => agent.id === id);
      if (index >= 0) agents.value[index] = data;
    }
    return { error, data };
  }

  async function deleteAgent(id: number) {
    const { error } = await request({ url: `agents/${id}`, method: 'delete' });
    if (!error) {
      agents.value = agents.value.filter(agent => agent.id !== id);
      if (currentAgentId.value === id) currentAgentId.value = agents.value.find(agent => agent.isDefault)?.id || null;
    }
    return { error };
  }

  async function duplicateAgent(id: number, name?: string) {
    const { error, data } = await request<Api.Agent.Item>({
      url: `agents/${id}/duplicate`,
      method: 'post',
      data: name ? { name } : undefined
    });
    if (!error && data) {
      agents.value.unshift(data);
      currentAgentId.value = data.id;
    }
    return { error, data };
  }

  async function setDefaultAgent(id: number) {
    const { error, data } = await request<Api.Agent.Item>({ url: `agents/${id}/set-default`, method: 'post' });
    if (!error && data) {
      agents.value = agents.value.map(agent => ({ ...agent, isDefault: agent.id === data.id && data.scope === 'USER' }));
      const index = agents.value.findIndex(agent => agent.id === data.id);
      if (index >= 0) agents.value[index] = data;
      currentAgentId.value = data.id;
    }
    return { error, data };
  }

  async function createProvider(payload: Api.Agent.ModelProviderPayload) {
    const { error, data } = await request<Api.Agent.ModelProvider>({
      url: 'model-providers',
      method: 'post',
      data: payload
    });
    if (!error && data) providers.value.unshift(data);
    return { error, data };
  }

  async function updateProvider(id: number, payload: Api.Agent.ModelProviderPayload) {
    const { error, data } = await request<Api.Agent.ModelProvider>({
      url: `model-providers/${id}`,
      method: 'put',
      data: payload
    });
    if (!error && data) {
      const index = providers.value.findIndex(provider => provider.id === id);
      if (index >= 0) providers.value[index] = data;
    }
    return { error, data };
  }

  async function deleteProvider(id: number) {
    const { error } = await request({ url: `model-providers/${id}`, method: 'delete' });
    if (!error) providers.value = providers.value.filter(provider => provider.id !== id);
    return { error };
  }

  async function testProvider(id: number) {
    return request<Api.Agent.ProviderTestResult>({ url: `model-providers/${id}/test`, method: 'post' });
  }

  return {
    agents,
    providers,
    tools,
    currentAgentId,
    currentAgent,
    loading,
    loadAgents,
    loadProviders,
    loadTools,
    loadAll,
    setCurrentAgent,
    createAgent,
    updateAgent,
    deleteAgent,
    duplicateAgent,
    setDefaultAgent,
    createProvider,
    updateProvider,
    deleteProvider,
    testProvider
  };
});
