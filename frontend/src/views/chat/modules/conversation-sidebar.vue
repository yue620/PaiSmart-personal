<script setup lang="ts">
import { formatDistanceToNow } from 'date-fns';
import { zhCN } from 'date-fns/locale';

const chatStore = useChatStore();
const { searchKeyword, conversationId } = storeToRefs(chatStore);

// 格式化时间为相对时间
function formatTime(timestamp: string) {
  if (!timestamp) return '';
  try {
    return formatDistanceToNow(new Date(timestamp), {
      addSuffix: true,
      locale: zhCN
    });
  } catch {
    return timestamp;
  }
}

// 新建会话
function handleNewConversation() {
  chatStore.createNewConversation();
}

// 切换会话
function handleSwitchConversation(id: string) {
  chatStore.switchConversation(id);
}

// 组件挂载时加载会话列表
onMounted(() => {
  console.log('🚀 ConversationSidebar 组件已挂载');
  console.log('🔍 当前 conversations:', chatStore.conversations);
  console.log('🔍 filteredConversations:', chatStore.filteredConversations);

  chatStore.loadConversations();
});
</script>

<template>
  <div class="h-full flex flex-col border-r-1 border-#e5e7eb bg-#f9fafb dark:border-#374151 dark:bg-#1f2937">
    <!-- 顶部：新建会话按钮 -->
    <div class="p-4">
      <NButton type="primary" block @click="handleNewConversation">
        <template #icon>
          <icon-ic-round-add />
        </template>
        新建会话
      </NButton>
    </div>

    <!-- 搜索框 -->
    <div class="px-4 pb-4">
      <NInput v-model:value="searchKeyword" placeholder="搜索会话..." clearable>
        <template #prefix>
          <icon-ic-baseline-search class="text-16px" />
        </template>
      </NInput>
    </div>

    <!-- 会话列表 -->
    <div class="flex-1 overflow-y-auto">
      <template v-if="chatStore.filteredConversations.length > 0">
        <div
          v-for="conv in chatStore.filteredConversations"
          :key="conv.conversationId"
          class="conversation-item cursor-pointer border-b-1 border-#e5e7eb px-4 py-3 transition-colors dark:border-#374151 hover:bg-#f3f4f6 dark:hover:bg-#374151"
          :class="{
            'active bg-#e0e7ff dark:bg-#3730a3': conv.conversationId === conversationId
          }"
          @click="handleSwitchConversation(conv.conversationId)"
        >
          <div
            class="conversation-title mb-1 overflow-hidden text-ellipsis whitespace-nowrap text-14px font-500"
            :class="{
              'text-#4f46e5 dark:text-#818cf8': conv.conversationId === conversationId,
              'text-#111827 dark:text-#f9fafb': conv.conversationId !== conversationId
            }"
          >
            {{ conv.title || '新对话' }}
          </div>
          <div class="conversation-time text-12px text-#6b7280 dark:text-#9ca3af">
            {{ formatTime(conv.lastUpdate) }}
          </div>
        </div>
      </template>

      <!-- 空状态 -->
      <template v-else>
        <div class="h-200px flex flex-col items-center justify-center text-#9ca3af">
          <icon-ic-baseline-chat-bubble-outline class="mb-2 text-40px" />
          <div class="text-14px">
            {{ searchKeyword ? '未找到匹配的会话' : '暂无会话记录' }}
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
