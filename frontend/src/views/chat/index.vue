<script setup lang="ts">
import { useAuthStore } from '@/store/modules/auth';
import { useThemeStore } from '@/store/modules/theme';
import { useRouterPush } from '@/hooks/common/router';
import { useSvgIcon } from '@/hooks/common/icon';
import { $t } from '@/locales';
import ConversationSidebar from './modules/conversation-sidebar.vue';
import AgentIconBar from './modules/agent-icon-bar.vue';
import ChatList from './modules/chat-list.vue';
import InputBox from './modules/input-box.vue';
import AgentFormDrawer from './modules/agent-form-drawer.vue';

const authStore = useAuthStore();
const themeStore = useThemeStore();
const { routerPushByKey } = useRouterPush();
const { SvgIconVNode } = useSvgIcon();

const showDrawer = ref(false);
const editingAgent = ref<Api.Agent.Item | null>(null);

function handleEditAgent(agent: Api.Agent.Item) {
  editingAgent.value = agent;
  showDrawer.value = true;
}

function handleAddAgent() {
  editingAgent.value = null;
  showDrawer.value = true;
}

function handleLogout() {
  window.$dialog?.info({
    title: $t('common.tip'),
    content: $t('common.logoutConfirm'),
    positiveText: $t('common.confirm'),
    negativeText: $t('common.cancel'),
    onPositiveClick: async () => {
      await authStore.logout();
    }
  });
}

function handleNavSelect(key: string) {
  if (key === 'logout') {
    handleLogout();
  } else if (key === 'theme-toggle') {
    themeStore.toggleThemeScheme();
  } else {
    routerPushByKey(key as any);
  }
}

const dropdownOptions = computed(() => {
  const adminItems = authStore.isAdmin
    ? [
        { label: '聊天记录', key: 'chat-history', icon: SvgIconVNode({ icon: 'lucide:history', fontSize: 16 }) },
        { label: '知识库', key: 'knowledge-base', icon: SvgIconVNode({ icon: 'lucide:folder', fontSize: 16 }) },
        { label: '组织标签', key: 'org-tag', icon: SvgIconVNode({ icon: 'lucide:tags', fontSize: 16 }) },
        { label: '用户管理', key: 'user', icon: SvgIconVNode({ icon: 'lucide:users', fontSize: 16 }) },
        { type: 'divider', key: 'd1' }
      ]
    : [];

  return [
    ...adminItems,
    { label: '个人中心', key: 'personal-center', icon: SvgIconVNode({ icon: 'lucide:settings', fontSize: 16 }) },
    {
      label: themeStore.darkMode ? '浅色模式' : '深色模式',
      key: 'theme-toggle',
      icon: SvgIconVNode({ icon: themeStore.darkMode ? 'lucide:sun' : 'lucide:moon', fontSize: 16 })
    },
    { type: 'divider', key: 'd2' },
    { label: '退出登录', key: 'logout', icon: SvgIconVNode({ icon: 'lucide:log-out', fontSize: 16 }) }
  ];
});

const sidebarCollapsed = ref(false);
</script>

<template>
  <div class="chat-page">
    <!-- Left sidebar -->
    <div class="chat-sidebar" :class="{ collapsed: sidebarCollapsed }">
      <!-- Logo -->
      <div class="sidebar-header">
        <div class="flex items-center gap-2">
          <SystemLogo class="text-22px text-#18181b dark:text-#fafafa" />
          <span v-show="!sidebarCollapsed" class="text-15px font-700 text-#18181b dark:text-#fafafa">My RAG Agent</span>
        </div>
        <button class="collapse-btn" @click="sidebarCollapsed = !sidebarCollapsed">
          <icon-lucide:panel-left-close v-if="!sidebarCollapsed" class="text-16px" />
          <icon-lucide:panel-left-open v-else class="text-16px" />
        </button>
      </div>

      <!-- Expanded: conversation sidebar with integrated agent selector -->
      <div v-show="!sidebarCollapsed" class="flex flex-1 min-h-0 flex-col">
        <ConversationSidebar class="flex-1 min-h-0" @edit-agent="handleEditAgent" @add-agent="handleAddAgent" />
      </div>

      <!-- Collapsed: icon-only agent bar -->
      <div v-show="sidebarCollapsed" class="flex-1 min-h-0">
        <AgentIconBar class="h-full" @edit-agent="handleEditAgent" @add-agent="handleAddAgent" />
      </div>

      <!-- Bottom user area -->
      <div class="sidebar-footer">
        <NDropdown
          trigger="click"
          placement="top-start"
          :options="dropdownOptions"
          @select="handleNavSelect"
        >
          <button class="user-btn">
            <div class="user-avatar">
              {{ authStore.userInfo.username?.charAt(0)?.toUpperCase() || 'U' }}
            </div>
            <span v-show="!sidebarCollapsed" class="text-13px font-500 text-#18181b dark:text-#fafafa truncate">
              {{ authStore.userInfo.username }}
            </span>
          </button>
        </NDropdown>
      </div>
    </div>

    <!-- Chat area -->
    <div class="chat-main">
      <ChatList />
      <InputBox />
    </div>

    <!-- Agent form drawer -->
    <AgentFormDrawer v-model:show="showDrawer" :agent="editingAgent" />
  </div>
</template>

<style scoped>
.chat-page {
  height: 100vh;
  display: flex;
  background: #fafafa;
}

:root.dark .chat-page {
  background: #09090b;
}

.chat-sidebar {
  width: 280px;
  display: flex;
  flex-direction: column;
  border-right: 1px solid #e4e4e7;
  background: #fff;
  transition: width 0.2s ease;
  flex-shrink: 0;
}

.chat-sidebar.collapsed {
  width: 60px;
}

:root.dark .chat-sidebar {
  border-right-color: #27272a;
  background: #18181b;
}

.sidebar-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 12px;
  border-bottom: 1px solid #e4e4e7;
  flex-shrink: 0;
}

:root.dark .sidebar-header {
  border-bottom-color: #27272a;
}

.collapse-btn {
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: #71717a;
  cursor: pointer;
  transition: all 0.15s ease;
}

.collapse-btn:hover {
  background: #f4f4f5;
  color: #18181b;
}

:root.dark .collapse-btn:hover {
  background: #27272a;
  color: #fafafa;
}

.sidebar-footer {
  border-top: 1px solid #e4e4e7;
  padding: 8px;
  flex-shrink: 0;
}

:root.dark .sidebar-footer {
  border-top-color: #27272a;
}

.user-btn {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px;
  border: none;
  border-radius: 8px;
  background: transparent;
  cursor: pointer;
  transition: background 0.15s ease;
}

.user-btn:hover {
  background: #f4f4f5;
}

:root.dark .user-btn:hover {
  background: #27272a;
}

.user-avatar {
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 8px;
  background: #18181b;
  color: #fafafa;
  font-size: 12px;
  font-weight: 600;
  flex-shrink: 0;
}

:root.dark .user-avatar {
  background: #3f3f46;
  color: #fafafa;
}

.chat-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
</style>
