<script setup lang="ts">
import { formatDistanceToNow } from 'date-fns';
import { zhCN } from 'date-fns/locale';

const emit = defineEmits<{
  editAgent: [agent: Api.Agent.Item];
  addAgent: [];
}>();

const chatStore = useChatStore();
const agentStore = useAgentStore();
const { searchKeyword, conversationId } = storeToRefs(chatStore);
const { currentAgent, agents, currentAgentId } = storeToRefs(agentStore);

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

const editingId = ref<string>('');
const editingTitle = ref<string>('');

function handleStartRename(conv: Api.Chat.Conversation) {
  editingId.value = conv.conversationId;
  editingTitle.value = conv.title || '';
}

function handleFinishRename() {
  if (editingId.value && editingTitle.value.trim()) {
    chatStore.renameConversation(editingId.value, editingTitle.value.trim());
  }
  editingId.value = '';
  editingTitle.value = '';
}

function handleDelete(id: string) {
  chatStore.deleteConversation(id);
  showContextMenu.value = false;
}

const showContextMenu = ref(false);
const contextMenuPos = ref({ x: 0, y: 0 });
const contextConv = ref<Api.Chat.Conversation | null>(null);

function handleContextMenu(e: MouseEvent, conv: Api.Chat.Conversation) {
  e.preventDefault();
  contextConv.value = conv;
  contextMenuPos.value = { x: e.clientX, y: e.clientY };
  showContextMenu.value = true;
}

function handleClickOutside() {
  showContextMenu.value = false;
}

function handleEditAgent() {
  if (currentAgent.value) {
    emit('editAgent', currentAgent.value);
  }
}

function handleSelectAgent(id: number) {
  agentStore.setCurrentAgent(id);
}

function isEmoji(str: string) {
  return /\p{Emoji_Presentation}/u.test(str);
}

function getInitials(name: string) {
  return name.slice(0, 1).toUpperCase();
}

const showAgentSelector = ref(false);

onMounted(() => {
  chatStore.loadConversations();
  agentStore.loadAll();
});
</script>

<template>
  <div class="sidebar-content">
    <!-- New Chat button -->
    <div class="px-3 pt-3 pb-1">
      <button class="new-chat-btn" @click="handleNewConversation">
        <icon-lucide:plus class="text-16px" />
        <span>New Chat</span>
      </button>
    </div>

    <!-- Agent selector -->
    <div class="px-3 py-1">
      <button class="nav-item" @click="showAgentSelector = !showAgentSelector">
        <icon-lucide:bot class="text-16px op-60" />
        <span class="flex-1 text-left truncate">{{ currentAgent?.name || 'Select Agent' }}</span>
        <icon-lucide:chevron-down class="text-14px op-40 transition-transform" :class="{ 'rotate-180': showAgentSelector }" />
      </button>

      <!-- Agent dropdown list -->
      <div v-if="showAgentSelector" class="agent-list">
        <div
          v-for="agent in agents"
          :key="agent.id"
          class="agent-item"
          :class="{ active: currentAgentId === agent.id }"
          @click="handleSelectAgent(agent.id); showAgentSelector = false"
          @dblclick="emit('editAgent', agent)"
        >
          <span v-if="agent.icon && isEmoji(agent.icon)" class="text-16px">{{ agent.icon }}</span>
          <SvgIcon v-else-if="agent.icon" :icon="'lucide:' + agent.icon" class="text-14px" />
          <span v-else class="text-12px font-600">{{ getInitials(agent.name) }}</span>
          <span class="flex-1 truncate text-13px">{{ agent.name }}</span>
          <span class="text-11px op-40">{{ agent.modelName }}</span>
        </div>
      </div>
    </div>

    <!-- Search -->
    <div class="px-3 pb-1">
      <NInput v-model:value="searchKeyword" placeholder="Search..." clearable size="small">
        <template #prefix>
          <icon-lucide:search class="text-14px text-#a1a1aa" />
        </template>
      </NInput>
    </div>

    <!-- Current agent info & edit -->
    <div v-if="currentAgent" class="px-3 py-1">
      <button class="nav-item" @click="handleEditAgent">
        <icon-lucide:settings-2 class="text-16px op-60" />
        <span class="flex-1 text-left truncate text-12px">Edit Agent</span>
      </button>
    </div>

    <!-- Recents label -->
    <div class="px-4 pt-2 pb-1">
      <span class="text-11px font-500 text-#a1a1aa uppercase tracking-wider">Recents</span>
    </div>

    <!-- Conversation list -->
    <div class="flex-1 overflow-y-auto px-2" @click="handleClickOutside">
      <template v-if="filteredConversations.length > 0">
        <div
          v-for="conv in filteredConversations"
          :key="conv.conversationId"
          class="conv-item"
          :class="{ active: conv.conversationId === conversationId }"
          @click="handleSwitchConversation(conv.conversationId)"
          @dblclick="handleStartRename(conv)"
          @contextmenu="handleContextMenu($event, conv)"
        >
          <template v-if="editingId === conv.conversationId">
            <input
              v-model="editingTitle"
              class="conv-rename-input"
              @blur="handleFinishRename"
              @keydown.enter="handleFinishRename"
              @keydown.escape="editingId = ''"
              @click.stop
              autofocus
            />
          </template>
          <template v-else>
            <div class="conv-title">
              {{ conv.title || 'New Chat' }}
            </div>
            <div class="conv-time">
              {{ formatTime(conv.lastUpdate) }}
            </div>
          </template>
        </div>
      </template>

      <template v-else>
        <div class="h-120px flex flex-col items-center justify-center text-#a1a1aa">
          <icon-lucide:message-circle class="mb-2 text-28px op-30" />
          <div class="text-12px op-60">
            {{ searchKeyword ? 'No matches' : 'No conversations' }}
          </div>
        </div>
      </template>
    </div>

    <!-- Context menu -->
    <Teleport to="body">
      <div
        v-if="showContextMenu && contextConv"
        class="context-menu"
        :style="{ left: contextMenuPos.x + 'px', top: contextMenuPos.y + 'px' }"
      >
        <div class="context-menu-item" @click="handleStartRename(contextConv!); showContextMenu = false">
          <icon-lucide:pencil class="text-14px" />
          <span>Rename</span>
        </div>
        <div class="context-menu-item danger" @click="handleDelete(contextConv!.conversationId)">
          <icon-lucide:trash-2 class="text-14px" />
          <span>Delete</span>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.sidebar-content {
  height: 100%;
  display: flex;
  flex-direction: column;
}

.new-chat-btn {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 9px 0;
  border: 1px solid #e4e4e7;
  border-radius: 8px;
  background: transparent;
  color: #18181b;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.15s ease;
}

.new-chat-btn:hover {
  background: #f4f4f5;
}

:root.dark .new-chat-btn {
  border-color: #3f3f46;
  color: #fafafa;
}

:root.dark .new-chat-btn:hover {
  background: #27272a;
}

.nav-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #18181b;
  font-size: 13px;
  cursor: pointer;
  transition: background 0.15s ease;
}

.nav-item:hover {
  background: #f4f4f5;
}

:root.dark .nav-item {
  color: #fafafa;
}

:root.dark .nav-item:hover {
  background: #27272a;
}

.agent-list {
  margin-top: 4px;
  padding: 4px;
  border: 1px solid #e4e4e7;
  border-radius: 8px;
  background: #fff;
  max-height: 200px;
  overflow-y: auto;
}

:root.dark .agent-list {
  border-color: #3f3f46;
  background: #27272a;
}

.agent-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  border-radius: 6px;
  cursor: pointer;
  color: #52525b;
  transition: all 0.12s ease;
}

.agent-item:hover {
  background: #f4f4f5;
  color: #18181b;
}

.agent-item.active {
  background: #f4f4f5;
  color: #18181b;
}

:root.dark .agent-item {
  color: #a1a1aa;
}

:root.dark .agent-item:hover,
:root.dark .agent-item.active {
  background: #3f3f46;
  color: #fafafa;
}

.conv-item {
  padding: 8px 12px;
  margin-bottom: 1px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.12s ease;
}

.conv-item:hover {
  background: #f4f4f5;
}

:root.dark .conv-item:hover {
  background: #27272a;
}

.conv-item.active {
  background: #f4f4f5;
}

:root.dark .conv-item.active {
  background: #27272a;
}

.conv-title {
  font-size: 13px;
  font-weight: 400;
  color: #18181b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  margin-bottom: 1px;
}

:root.dark .conv-title {
  color: #e4e4e7;
}

.conv-time {
  font-size: 11px;
  color: #a1a1aa;
}

.conv-rename-input {
  width: 100%;
  padding: 2px 4px;
  font-size: 13px;
  border: 1px solid #3b82f6;
  border-radius: 4px;
  outline: none;
  background: transparent;
  color: inherit;
}

.context-menu {
  position: fixed;
  z-index: 9999;
  min-width: 140px;
  padding: 4px;
  border: 1px solid #e4e4e7;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 4px 12px rgb(0 0 0 / 10%);
}

:root.dark .context-menu {
  border-color: #3f3f46;
  background: #27272a;
  box-shadow: 0 4px 12px rgb(0 0 0 / 30%);
}

.context-menu-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  border-radius: 6px;
  font-size: 13px;
  color: #18181b;
  cursor: pointer;
  transition: background 0.12s ease;
}

.context-menu-item:hover {
  background: #f4f4f5;
}

:root.dark .context-menu-item {
  color: #e4e4e7;
}

:root.dark .context-menu-item:hover {
  background: #3f3f46;
}

.context-menu-item.danger {
  color: #ef4444;
}

.context-menu-item.danger:hover {
  background: #fef2f2;
}

:root.dark .context-menu-item.danger:hover {
  background: #3f1d1d;
}
</style>
