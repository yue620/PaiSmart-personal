<script setup lang="ts">
const show = defineModel<boolean>('show', { default: false });

defineProps<{
  agent?: Api.Agent.Item | null;
}>();

const agentStore = useAgentStore();

const formData = ref<Api.Agent.Payload>({});

const isEdit = computed(() => !!formData.value);

watch(show, val => {
  if (!val) return;
  // will be fully implemented in a later commit
});

async function handleSubmit() {
  // placeholder - full implementation in later commit
  show.value = false;
}
</script>

<template>
  <NDrawer v-model:show="show" :width="520" placement="right">
    <NDrawerContent :title="isEdit ? 'Edit Agent' : 'New Agent'" closable>
      <div class="text-#9ca3af">Agent form coming soon...</div>
      <template #footer>
        <NButton type="primary" @click="handleSubmit">Save</NButton>
      </template>
    </NDrawerContent>
  </NDrawer>
</template>
