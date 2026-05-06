<script setup lang="ts">
import AgentIconBar from './modules/agent-icon-bar.vue';
import ConversationSidebar from './modules/conversation-sidebar.vue';
import ChatList from './modules/chat-list.vue';
import InputBox from './modules/input-box.vue';
import AgentFormDrawer from './modules/agent-form-drawer.vue';

const iconBarRef = ref<InstanceType<typeof AgentIconBar>>();

function handleEditAgent(agent: Api.Agent.Item) {
  iconBarRef.value?.handleEditAgent(agent);
}
</script>

<template>
  <div class="h-full flex overflow-hidden">
    <!-- Agent icon bar -->
    <AgentIconBar ref="iconBarRef" class="w-60px flex-shrink-0" />

    <!-- Conversation sidebar -->
    <ConversationSidebar class="w-260px flex-shrink-0" @edit-agent="handleEditAgent" />

    <!-- Chat area -->
    <div class="min-w-0 flex flex-col flex-1 gap-4">
      <ChatList />
      <InputBox />
    </div>

    <!-- Agent form drawer -->
    <AgentFormDrawer
      v-if="iconBarRef"
      v-model:show="iconBarRef.showDrawer"
      :agent="iconBarRef.editingAgent"
    />
  </div>
</template>

<style scoped></style>
