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
  if (e.key === 'Enter') {
    e.preventDefault();

    if (!e.shiftKey && !e.ctrlKey) {
      handleSend();
    } else insertNewline();
  }
};
</script>

<template>
  <div class="relative w-full b-1 b-#1c1c1c20 bg-#fff p-4 card-wrapper dark:bg-#1c1c1c">
    <textarea
      ref="inputRef"
      v-model.trim="input.message"
      placeholder="Send a message..."
      class="min-h-10 w-full cursor-text resize-none b-none bg-transparent color-#333 caret-[rgb(var(--primary-color))] outline-none dark:color-#f1f1f1"
      @keydown="handShortcut"
    />
    <div class="flex items-center justify-between pt-2">
      <div class="flex items-center gap-3 text-14px color-gray-500">
        <div class="flex items-center gap-1">
          <icon-eos-icons:loading v-if="wsStatus === 'CONNECTING'" class="text-18px color-yellow" />
          <icon-fluent:plug-connected-checkmark-20-filled v-else-if="wsStatus === 'OPEN'" class="text-18px color-green" />
          <icon-tabler:plug-connected-x v-else class="text-18px color-red" />
        </div>
        <span v-if="agentStore.currentAgent" class="text-12px op-60">
          {{ agentStore.currentAgent.name }} / {{ agentStore.currentAgent.modelName }}
        </span>
      </div>
      <NButton :disabled="sendable" strong circle type="primary" @click="handleSend">
        <template #icon>
          <icon-material-symbols:stop-rounded v-if="isSending" />
          <icon-guidance:send v-else />
        </template>
      </NButton>
    </div>
  </div>
</template>

<style scoped></style>
