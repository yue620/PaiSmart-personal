<script setup lang="ts">
const emit = defineEmits<{
  editAgent: [agent: Api.Agent.Item];
  addAgent: [];
}>();

const agentStore = useAgentStore();
const { agents, currentAgentId } = storeToRefs(agentStore);

function handleSelectAgent(id: number) {
  agentStore.setCurrentAgent(id);
}

function isEmoji(str: string) {
  return /\p{Emoji_Presentation}/u.test(str);
}

function getInitials(name: string) {
  return name.slice(0, 1).toUpperCase();
}
</script>

<template>
  <div class="icon-bar">
    <div class="flex-1 flex flex-col items-center gap-1.5 overflow-y-auto py-3">
      <NTooltip v-for="agent in agents" :key="agent.id" placement="right">
        <template #trigger>
          <div
            class="agent-icon"
            :class="[currentAgentId === agent.id ? 'active' : 'inactive']"
            @click="handleSelectAgent(agent.id)"
            @dblclick="emit('editAgent', agent)"
          >
            <span v-if="agent.icon && isEmoji(agent.icon)" class="text-18px">{{ agent.icon }}</span>
            <SvgIcon v-else-if="agent.icon" :icon="'lucide:' + agent.icon" class="text-16px" />
            <span v-else class="text-12px font-600">{{ getInitials(agent.name) }}</span>
          </div>
        </template>
        <div>
          <div class="font-600">{{ agent.name }}</div>
          <div v-if="agent.description" class="mt-1 text-12px op-80">{{ agent.description }}</div>
        </div>
      </NTooltip>
    </div>

    <div class="flex flex-col items-center gap-1.5 border-t border-#e4e4e7 py-3 dark:border-#27272a">
      <NTooltip placement="right">
        <template #trigger>
          <div class="agent-icon inactive" @click="emit('addAgent')">
            <icon-lucide:plus class="text-16px" />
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
}

.agent-icon {
  width: 36px;
  height: 36px;
  min-height: 36px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.agent-icon.active {
  background: #18181b;
  color: #fff;
}

:root.dark .agent-icon.active {
  background: #fafafa;
  color: #18181b;
}

.agent-icon.inactive {
  background: transparent;
  color: #71717a;
}

.agent-icon.inactive:hover {
  background: #f4f4f5;
  color: #18181b;
}

:root.dark .agent-icon.inactive {
  color: #a1a1aa;
}

:root.dark .agent-icon.inactive:hover {
  background: #27272a;
  color: #fafafa;
}
</style>
