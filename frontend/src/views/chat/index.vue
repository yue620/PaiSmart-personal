<script setup lang="ts">
import ConversationSidebar from './modules/conversation-sidebar.vue';
import ChatList from './modules/chat-list.vue';
import InputBox from './modules/input-box.vue';
</script>

<template>
  <div class="h-full flex overflow-hidden">
    <!-- 左侧会话列表 -->
    <ConversationSidebar class="w-260px flex-shrink-0" />

    <!-- 右侧聊天区域 -->
    <div class="min-w-0 flex flex-col flex-1 gap-4">
      <ChatList />
      <InputBox />
    </div>
  </div>
</template>

<style scoped></style>
