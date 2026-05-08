<script setup lang="ts">
const chatStore = useChatStore();
const agentStore = useAgentStore();
const { input, list, wsStatus, wsData } = storeToRefs(chatStore);

const latestMessage = computed(() => {
  return list.value[list.value.length - 1] ?? {};
});

const isSending = computed(() => {
  return (
    latestMessage.value?.role === 'assistant' && ['loading', 'pending'].includes(latestMessage.value?.status || '')
  );
});

const sendable = computed(
  () => (!input.value.message && !isSending) || ['CLOSED', 'CONNECTING'].includes(wsStatus.value)
);

watch(wsData, val => {
  if (!val) return;
  chatStore.handleWsMessage(val);
});

const handleSend = async () => {
  if (isSending.value) {
    const { error, data } = await request<Api.Chat.Token>({ url: 'chat/websocket-token', baseURL: 'proxy-api' });
    if (error) return;

    chatStore.wsSend(JSON.stringify({
      type: 'stop',
      runId: chatStore.currentRunId,
      _internal_cmd_token: data.cmdToken
    }));

    list.value[list.value.length - 1].status = 'finished';
    if (!latestMessage.value.content) list.value.pop();
    return;
  }

  if (!chatStore.conversationId) {
    chatStore.conversationId = crypto.randomUUID();
  }

  const runId = `run_${Date.now()}`;
  chatStore.currentRunId = runId;

  list.value.push({
    content: input.value.message,
    role: 'user'
  });

  chatStore.wsSend(
    JSON.stringify({
      type: 'message',
      content: input.value.message,
      conversationId: chatStore.conversationId,
      agentId: agentStore.currentAgentId,
      runId
    })
  );

  list.value.push({
    content: '',
    role: 'assistant',
    status: 'pending',
    toolCalls: []
  });
  input.value.message = '';
};

const inputRef = ref();

const insertNewline = () => {
  const textarea = inputRef.value;
  const start = textarea.selectionStart;
  const end = textarea.selectionEnd;

  input.value.message = `${input.value.message.substring(0, start)}\n${input.value.message.substring(end)}`;

  nextTick(() => {
    textarea.selectionStart = start + 1;
    textarea.selectionEnd = start + 1;
    textarea.focus();
  });
};

const handShortcut = (e: KeyboardEvent) => {
  if (e.key === 'Enter' && !e.isComposing) {
    e.preventDefault();

    if (!e.shiftKey && !e.ctrlKey) {
      handleSend();
    } else insertNewline();
  }
};
</script>

<template>
  <div class="input-area">
    <div class="input-container">
      <div class="input-box">
        <textarea
          ref="inputRef"
          v-model.trim="input.message"
          placeholder="Write a message..."
          class="input-textarea"
          rows="1"
          @keydown="handShortcut"
        />
        <div class="input-footer">
          <div class="flex items-center gap-2">
            <div class="status-dot">
              <icon-eos-icons:loading v-if="wsStatus === 'CONNECTING'" class="text-12px text-#f59e0b" />
              <span v-else-if="wsStatus === 'OPEN'" class="dot dot-green" />
              <span v-else class="dot dot-red" />
            </div>
            <span v-if="agentStore.currentAgent" class="text-12px text-#a1a1aa">
              {{ agentStore.currentAgent.name }} / {{ agentStore.currentAgent.modelName }}
            </span>
          </div>
          <button :disabled="sendable" class="send-btn" @click="handleSend">
            <icon-material-symbols:stop-rounded v-if="isSending" class="text-18px" />
            <icon-lucide:arrow-up v-else class="text-18px" />
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.input-area {
  padding: 0 0 24px;
  background: transparent;
}

.input-container {
  max-width: 48rem;
  margin: 0 auto;
  padding: 0 24px;
}

.input-box {
  border: 1px solid #d4d4d8;
  border-radius: 16px;
  background: #fff;
  overflow: hidden;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.input-box:focus-within {
  border-color: #a1a1aa;
  box-shadow: 0 0 0 1px rgba(161, 161, 170, 0.2);
}

:root.dark .input-box {
  background: #27272a;
  border-color: #3f3f46;
}

:root.dark .input-box:focus-within {
  border-color: #52525b;
  box-shadow: 0 0 0 1px rgba(82, 82, 91, 0.3);
}

.input-textarea {
  width: 100%;
  min-height: 24px;
  max-height: 200px;
  padding: 16px 18px 4px;
  border: none;
  background: transparent;
  color: #18181b;
  font-size: 15px;
  line-height: 1.5;
  resize: none;
  outline: none;
  font-family: inherit;
}

:root.dark .input-textarea {
  color: #fafafa;
}

.input-textarea::placeholder {
  color: #a1a1aa;
}

.input-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
}

.status-dot {
  display: flex;
  align-items: center;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  display: inline-block;
}

.dot-green {
  background: #22c55e;
}

.dot-red {
  background: #ef4444;
}

.send-btn {
  width: 34px;
  height: 34px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: none;
  border-radius: 10px;
  background: #18181b;
  color: #fff;
  cursor: pointer;
  transition: opacity 0.15s ease;
}

.send-btn:hover {
  opacity: 0.85;
}

.send-btn:disabled {
  opacity: 0.25;
  cursor: not-allowed;
}

:root.dark .send-btn {
  background: #fafafa;
  color: #18181b;
}
</style>
