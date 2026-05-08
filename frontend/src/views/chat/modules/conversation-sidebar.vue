<script setup lang="ts">
import { formatDistanceToNow } from 'date-fns';
import { zhCN } from 'date-fns/locale';

const emit = defineEmits<{
  editAgent: [agent: Api.Agent.Item];
}>();

const chatStore = useChatStore();
const agentStore = useAgentStore();
const { searchKeyword, conversationId } = storeToRefs(chatStore);
const { currentAgent } = storeToRefs(agentStore);

const filteredConversations = computed(() => {
  let list = chatStore.filteredConversations;
  const agentId = agentStore.currentAgentId;
  if (agentId) {
    list = list.filter(conv => !conv.agentId || conv.agentId === agentId);
  }
  return list;
});

function formatTime(timestamp: string) {
  if (!timestamp) return '';
  try {
    return formatDistanceToNow(new Date(timestamp), { addSuffix: true, locale: zhCN });
  } catch {
    return timestamp;
  }
}

function handleNewConversation() {
  chatStore.createNewConversation(agentStore.currentAgentId);
}

function handleSwitchConversation(id: string) {
  chatStore.switchConversation(id);
}

function handleEditAgent() {
  if (currentAgent.value) {
    emit('editAgent', currentAgent.value);
  }
}

onMounted(() => {
  chatStore.loadConversations();
});
</script>

<template>
  <div class="h-full flex flex-col border-r-1 border-#e5e7eb bg-#f9fafb dark:border-#374151 dark:bg-#1f2937">
    <!-- Agent info header -->
    <div v-if="currentAgent" class="border-b-1 border-#e5e7eb px-4 py-3 dark:border-#374151">
      <div class="flex items-center justify-between">
        <div class="min-w-0 flex items-center gap-2 flex-1">
          <SvgIcon v-if="currentAgent.icon" :icon="'lucide:' + currentAgent.icon" class="flex-shrink-0 text-18px text-primary" />
          <div class="min-w-0">
            <div class="overflow-hidden text-ellipsis whitespace-nowrap text-15px font-600 text-#111827 dark:text-#f9fafb">
              {{ currentAgent.name }}
            </div>
            <div class="overflow-hidden text-ellipsis whitespace-nowrap text-12px text-#6b7280 dark:text-#9ca3af">
              {{ currentAgent.modelName }}
            </div>
          </div>
        </div>
        <NButton quaternary size="small" @click="handleEditAgent">
          <template #icon>
            <icon-ic-round-edit class="text-14px" />
          </template>
        </NButton>
      </div>
    </div>

    <!-- New conversation button -->
    <div class="p-4">
      <NButton type="primary" block @click="handleNewConversation">
        <template #icon>
          <icon-ic-round-add />
        </template>
        New Chat
      </NButton>
    </div>

    <!-- Search -->
    <div class="px-4 pb-4">
      <NInput v-model:value="searchKeyword" placeholder="Search..." clearable>
        <template #prefix>
          <icon-ic-baseline-search class="text-16px" />
        </template>
      </NInput>
    </div>

    <!-- Conversation list -->
    <div class="flex-1 overflow-y-auto">
      <template v-if="filteredConversations.length > 0">
        <div
          v-for="conv in filteredConversations"
          :key="conv.conversationId"
          class="conversation-item cursor-pointer border-b-1 border-#e5e7eb px-4 py-3 transition-colors dark:border-#374151 hover:bg-#f3f4f6 dark:hover:bg-#374151"
          :class="{ 'active bg-#e0e7ff dark:bg-#3730a3': conv.conversationId === conversationId }"
          @click="handleSwitchConversation(conv.conversationId)"
        >
          <div
            class="mb-1 overflow-hidden text-ellipsis whitespace-nowrap text-14px font-500"
            :class="{
              'text-#4f46e5 dark:text-#818cf8': conv.conversationId === conversationId,
              'text-#111827 dark:text-#f9fafb': conv.conversationId !== conversationId
            }"
          >
            {{ conv.title || 'New Chat' }}
          </div>
          <div class="text-12px text-#6b7280 dark:text-#9ca3af">
            {{ formatTime(conv.lastUpdate) }}
          </div>
        </div>
      </template>

      <template v-else>
        <div class="h-200px flex flex-col items-center justify-center text-#9ca3af">
          <icon-ic-baseline-chat-bubble-outline class="mb-2 text-40px" />
          <div class="text-14px">
            {{ searchKeyword ? 'No matches found' : 'No conversations yet' }}
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
.conversation-item.active {
  border-left: 3px solid rgb(79 70 229);
}
</style>
