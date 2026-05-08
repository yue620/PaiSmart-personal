import { useWebSocket } from '@vueuse/core';

export const useChatStore = defineStore(SetupStoreId.Chat, () => {
  const conversationId = ref<string>('');
  const input = ref<Api.Chat.Input>({ message: '' });
  const list = ref<Api.Chat.Message[]>([]);

  const conversations = ref<Api.Chat.Conversation[]>([]);
  const searchKeyword = ref<string>('');

  const currentAgentId = ref<number | null>(null);
  const currentRunId = ref<string>('');
  const toolCalls = ref<Api.Agent.ToolCallEvent[]>([]);

  const store = useAuthStore();

  const {
    status: wsStatus,
    data: wsData,
    send: wsSend,
    open: wsOpen,
    close: wsClose
  } = useWebSocket(`/proxy-ws/chat/${store.token}`, {
    autoReconnect: true
  });

  const scrollToBottom = ref<null | (() => void)>(null);

  const createNewConversation = (agentId?: number | null) => {
    conversationId.value = crypto.randomUUID();
    list.value = [];
    input.value.message = '';
    toolCalls.value = [];
    if (agentId !== undefined) currentAgentId.value = agentId;

    const newConversation: Api.Chat.Conversation = {
      conversationId: conversationId.value,
      title: 'New Chat',
      lastUpdate: new Date().toISOString(),
      agentId: currentAgentId.value ?? undefined
    };

    conversations.value.unshift(newConversation);
  };

  const loadConversations = async () => {
    const { error, data } = await request<Api.Chat.Conversation[]>({
      url: 'conversations'
    });

    if (!error && data) {
      conversations.value = data;
    }
  };

  const switchConversation = (id: string) => {
    conversationId.value = id;
    list.value = [];
    toolCalls.value = [];
  };

  const renameConversation = async (id: string, title: string) => {
    const { error } = await request({
      url: `conversations/${id}/title`,
      method: 'PATCH',
      data: { title }
    });
    if (!error) {
      const conv = conversations.value.find(c => c.conversationId === id);
      if (conv) conv.title = title;
    }
  };

  const deleteConversation = async (id: string) => {
    const { error } = await request({
      url: `conversations/${id}`,
      method: 'DELETE'
    });
    if (!error) {
      conversations.value = conversations.value.filter(c => c.conversationId !== id);
      if (conversationId.value === id) {
        createNewConversation(currentAgentId.value);
      }
    }
  };

  const filteredConversations = computed(() => {
    if (!searchKeyword.value) return conversations.value;
    const keyword = searchKeyword.value.toLowerCase();
    return conversations.value.filter(conv => conv.title?.toLowerCase().includes(keyword));
  });

  function handleWsMessage(raw: string) {
    let data: any;
    try {
      data = JSON.parse(raw);
    } catch {
      return;
    }

    // New envelope protocol: { version, type, runId, conversationId, payload }
    if (data.version && data.type) {
      handleEnvelopeEvent(data);
      return;
    }

    // Legacy protocol: { chunk, error, type: "completion" }
    handleLegacyEvent(data);
  }

  function handleEnvelopeEvent(data: Api.Chat.WebSocketEnvelope) {
    const assistant = list.value[list.value.length - 1];
    if (!assistant || assistant.role !== 'assistant') return;

    switch (data.type) {
      case 'run_started':
        currentRunId.value = data.runId;
        toolCalls.value = [];
        break;

      case 'assistant_delta':
        assistant.status = 'loading';
        assistant.content += data.payload?.content || '';
        break;

      case 'tool_start': {
        const tc: Api.Agent.ToolCallEvent = {
          toolCallId: data.payload.toolCallId,
          toolName: data.payload.toolName,
          displayName: data.payload.displayName,
          arguments: data.payload.arguments,
          status: 'pending'
        };
        toolCalls.value.push(tc);
        if (!assistant.toolCalls) assistant.toolCalls = [];
        assistant.toolCalls.push(tc);
        break;
      }

      case 'tool_result': {
        const existing = toolCalls.value.find(t => t.toolCallId === data.payload.toolCallId);
        if (existing) {
          existing.result = data.payload.result;
          existing.status = data.payload.status || 'success';
          existing.durationMs = data.payload.durationMs;
        }
        break;
      }

      case 'done':
        assistant.status = 'finished';
        setTimeout(() => loadConversations(), 3000);
        break;

      case 'stopped':
        assistant.status = 'finished';
        break;

      case 'error':
        assistant.status = 'error';
        break;
    }
  }

  function handleLegacyEvent(data: any) {
    const assistant = list.value[list.value.length - 1];
    if (!assistant) return;

    if (data.type === 'completion' && data.status === 'finished' && assistant.status !== 'error') {
      assistant.status = 'finished';
      setTimeout(() => loadConversations(), 10000);
    }

    if (data.error) {
      assistant.status = 'error';
    } else if (data.chunk) {
      assistant.status = 'loading';
      assistant.content += data.chunk;
    }
  }

  return {
    input,
    conversationId,
    list,
    wsStatus,
    wsData,
    wsSend,
    wsOpen,
    wsClose,
    scrollToBottom,
    currentAgentId,
    currentRunId,
    toolCalls,
    conversations,
    searchKeyword,
    createNewConversation,
    loadConversations,
    switchConversation,
    renameConversation,
    deleteConversation,
    filteredConversations,
    handleWsMessage
  };
});
