<script setup lang="ts">
const agentStore = useAgentStore();
const { agents, currentAgentId } = storeToRefs(agentStore);

const showDrawer = ref(false);
const editingAgent = ref<Api.Agent.Item | null>(null);

function handleSelectAgent(id: number) {
  agentStore.setCurrentAgent(id);
}

function handleAddAgent() {
  editingAgent.value = null;
  showDrawer.value = true;
}

function handleEditAgent(agent: Api.Agent.Item) {
  editingAgent.value = agent;
  showDrawer.value = true;
}

function isEmoji(str: string) {
  return /\p{Emoji_Presentation}/u.test(str);
}

function getInitials(name: string) {
  return name.slice(0, 1).toUpperCase();
}

onMounted(() => {
  agentStore.loadAll();
});

defineExpose({ showDrawer, editingAgent, handleEditAgent });
</script>

<template>
  <div class="icon-bar">
    <!-- Agent list -->
    <div class="flex-1 flex flex-col items-center gap-2 overflow-y-auto py-3">
      <NTooltip v-for="agent in agents" :key="agent.id" placement="right">
        <template #trigger>
          <div
            class="agent-icon"
            :class="[currentAgentId === agent.id ? 'active' : 'inactive']"
            @click="handleSelectAgent(agent.id)"
            @dblclick="handleEditAgent(agent)"
          >
            <span v-if="agent.icon && isEmoji(agent.icon)" class="text-22px">{{ agent.icon }}</span>
            <SvgIcon v-else-if="agent.icon" :icon="'lucide:' + agent.icon" class="text-20px" />
            <span v-else class="text-16px font-700">{{ getInitials(agent.name) }}</span>
          </div>
        </template>
        <div>
          <div class="font-600">{{ agent.name }}</div>
          <div v-if="agent.description" class="mt-1 text-12px op-80">{{ agent.description }}</div>
          <div class="mt-1 text-11px op-60">{{ agent.modelName }}</div>
        </div>
      </NTooltip>
    </div>

    <!-- Bottom actions -->
    <div class="flex flex-col items-center gap-2 border-t border-#e5e7eb py-3 dark:border-#374151">
      <NTooltip placement="right">
        <template #trigger>
          <div class="agent-icon inactive" @click="handleAddAgent">
            <icon-ic-round-add class="text-20px" />
          </div>
        </template>
        New Agent
      </NTooltip>
    </div>
  </div>
</template>

<style scoped>
.icon-bar {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  border-right: 1px solid var(--n-border-color, #e5e7eb);
  background: rgba(0, 0, 0, 0.02);
}

:root.dark .icon-bar {
  background: rgba(255, 255, 255, 0.02);
}

.agent-icon {
  width: 42px;
  height: 42px;
  min-height: 42px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
  cursor: pointer;
  transition: all 0.2s;
  overflow: hidden;
}

.agent-icon.active {
  background: var(--primary-color, rgb(79, 70, 229));
  color: #fff;
  box-shadow: 0 2px 8px rgba(79, 70, 229, 0.4);
}

.agent-icon.inactive {
  background: rgba(0, 0, 0, 0.06);
  color: #6b7280;
}

:root.dark .agent-icon.inactive {
  background: rgba(255, 255, 255, 0.08);
  color: #9ca3af;
}

.agent-icon.inactive:hover {
  background: rgba(0, 0, 0, 0.12);
}

:root.dark .agent-icon.inactive:hover {
  background: rgba(255, 255, 255, 0.15);
}
</style>
