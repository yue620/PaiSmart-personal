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

function getInitials(name: string) {
  return name.slice(0, 2);
}

onMounted(() => {
  agentStore.loadAll();
});

defineExpose({ showDrawer, editingAgent, handleEditAgent });
</script>

<template>
  <div class="h-full flex flex-col items-center border-r-1 border-#e5e7eb bg-#f3f4f6 py-3 dark:border-#374151 dark:bg-#111827">
    <!-- Agent list -->
    <div class="flex-1 flex flex-col items-center gap-2 overflow-y-auto px-1">
      <NTooltip v-for="agent in agents" :key="agent.id" placement="right">
        <template #trigger>
          <div
            class="agent-icon flex cursor-pointer items-center justify-center rounded-xl text-14px font-600 transition-all"
            :class="[
              currentAgentId === agent.id
                ? 'bg-primary text-white shadow-md'
                : 'bg-#e5e7eb text-#374151 dark:bg-#374151 dark:text-#d1d5db hover:bg-#d1d5db dark:hover:bg-#4b5563'
            ]"
            @click="handleSelectAgent(agent.id)"
            @dblclick="handleEditAgent(agent)"
          >
            <span v-if="agent.icon" class="text-20px">{{ agent.icon }}</span>
            <span v-else>{{ getInitials(agent.name) }}</span>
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
    <div class="flex flex-col items-center gap-2 border-t-1 border-#e5e7eb pt-3 dark:border-#374151">
      <NTooltip placement="right">
        <template #trigger>
          <div
            class="agent-icon flex cursor-pointer items-center justify-center rounded-xl bg-#e5e7eb text-#6b7280 transition-all dark:bg-#374151 dark:text-#9ca3af hover:bg-#d1d5db dark:hover:bg-#4b5563"
            @click="handleAddAgent"
          >
            <icon-ic-round-add class="text-20px" />
          </div>
        </template>
        New Agent
      </NTooltip>

      <NTooltip placement="right">
        <template #trigger>
          <RouterLink to="/settings/model-providers" custom>
            <template #default="{ navigate }">
              <div
                class="agent-icon flex cursor-pointer items-center justify-center rounded-xl bg-#e5e7eb text-#6b7280 transition-all dark:bg-#374151 dark:text-#9ca3af hover:bg-#d1d5db dark:hover:bg-#4b5563"
                @click="navigate"
              >
                <icon-ic-round-settings class="text-18px" />
              </div>
            </template>
          </RouterLink>
        </template>
        Model Providers
      </NTooltip>
    </div>
  </div>
</template>

<style scoped>
.agent-icon {
  width: 44px;
  height: 44px;
  min-height: 44px;
}
</style>
