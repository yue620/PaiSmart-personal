<script setup lang="ts">
import { NScrollbar } from 'naive-ui';
import { VueMarkdownItProvider } from 'vue-markdown-shiki';
import ChatMessage from './chat-message.vue';

defineOptions({
  name: 'ChatList'
});

const chatStore = useChatStore();
const { list, conversationId } = storeToRefs(chatStore);

const loading = ref(false);
const scrollbarRef = ref<InstanceType<typeof NScrollbar>>();

watch(() => [...list.value], scrollToBottom);

function scrollToBottom() {
  setTimeout(() => {
    scrollbarRef.value?.scrollBy({
      top: 999999999999999,
      behavior: 'auto'
    });
  }, 100);
}

watch(conversationId, () => {
  if (conversationId.value) {
    getList();
  } else {
    list.value = [];
  }
});

async function getList() {
  if (!conversationId.value) {
    loading.value = false;
    return;
  }

  const lastMsg = list.value[list.value.length - 1];
  if (lastMsg?.role === 'assistant' && ['loading', 'pending'].includes(lastMsg.status || '')) {
    return;
  }

  const targetId = conversationId.value;
  loading.value = true;
  const { error, data } = await request<Api.Chat.Message[]>({
    url: `conversations/${conversationId.value}/messages`
  });
  if (!error && conversationId.value === targetId) {
    list.value = data;
  }
  loading.value = false;
}

onMounted(() => {
  chatStore.scrollToBottom = scrollToBottom;
});
</script>

<template>
  <Suspense>
    <NScrollbar ref="scrollbarRef" class="h-0 flex-auto">
      <NSpin :show="loading">
        <VueMarkdownItProvider>
          <div class="mx-auto max-w-4xl">
            <ChatMessage v-for="(item, index) in list" :key="index" :msg="item" />
          </div>
        </VueMarkdownItProvider>
      </NSpin>
    </NScrollbar>
  </Suspense>
</template>

<style scoped></style>
