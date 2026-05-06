<script setup lang="ts">
const show = defineModel<boolean>('show', { default: false });

const props = defineProps<{
  agent?: Api.Agent.Item | null;
}>();

const agentStore = useAgentStore();

const defaultForm = (): Api.Agent.Payload => ({
  name: '',
  icon: '',
  description: '',
  providerId: undefined,
  modelName: '',
  systemPrompt: '',
  temperature: 0.7,
  topP: 1.0,
  maxTokens: 4096,
  enabledTools: [],
  enabled: true
});

const form = ref<Api.Agent.Payload>(defaultForm());
const saving = ref(false);

const isEdit = computed(() => !!props.agent);
const title = computed(() => (isEdit.value ? 'Edit Agent' : 'New Agent'));

const selectedProvider = computed(() => {
  return agentStore.providers.find(p => p.id === form.value.providerId);
});

const modelOptions = computed(() => {
  const provider = selectedProvider.value;
  if (!provider?.models) return [];
  return provider.models.map(m => ({
    label: m.displayName || m.name,
    value: m.name
  }));
});

const providerOptions = computed(() => {
  return agentStore.providers
    .filter(p => p.enabled)
    .map(p => ({
      label: `${p.name} (${p.protocol})`,
      value: p.id
    }));
});

const toolOptions = computed(() => {
  return agentStore.tools.map(t => ({
    label: t.displayName || t.name,
    value: t.name
  }));
});

watch(show, val => {
  if (!val) return;
  if (props.agent) {
    form.value = {
      name: props.agent.name,
      icon: props.agent.icon,
      description: props.agent.description,
      providerId: props.agent.providerId,
      modelName: props.agent.modelName,
      systemPrompt: props.agent.systemPrompt,
      temperature: props.agent.temperature ?? 0.7,
      topP: props.agent.topP ?? 1.0,
      maxTokens: props.agent.maxTokens ?? 4096,
      enabledTools: [...(props.agent.enabledTools || [])],
      enabled: props.agent.enabled
    };
  } else {
    form.value = defaultForm();
  }
});

watch(
  () => form.value.providerId,
  () => {
    if (!isEdit.value) {
      form.value.modelName = modelOptions.value[0]?.value || '';
    }
  }
);

async function handleSubmit() {
  if (!form.value.name?.trim()) {
    window.$message?.warning('Please enter agent name');
    return;
  }
  if (!form.value.providerId) {
    window.$message?.warning('Please select a provider');
    return;
  }
  if (!form.value.modelName) {
    window.$message?.warning('Please select a model');
    return;
  }

  saving.value = true;
  let result;
  if (isEdit.value && props.agent) {
    result = await agentStore.updateAgent(props.agent.id, form.value);
  } else {
    result = await agentStore.createAgent(form.value);
  }
  saving.value = false;

  if (!result.error) {
    window.$message?.success(isEdit.value ? 'Agent updated' : 'Agent created');
    show.value = false;
  }
}

async function handleDelete() {
  if (!props.agent) return;
  window.$dialog?.warning({
    title: 'Delete Agent',
    content: `Are you sure you want to delete "${props.agent.name}"?`,
    positiveText: 'Delete',
    negativeText: 'Cancel',
    async onPositiveClick() {
      const { error } = await agentStore.deleteAgent(props.agent!.id);
      if (!error) {
        window.$message?.success('Agent deleted');
        show.value = false;
      }
    }
  });
}

async function handleDuplicate() {
  if (!props.agent) return;
  saving.value = true;
  const { error } = await agentStore.duplicateAgent(props.agent.id);
  saving.value = false;
  if (!error) {
    window.$message?.success('Agent duplicated');
    show.value = false;
  }
}
</script>

<template>
  <NDrawer v-model:show="show" :width="520" placement="right">
    <NDrawerContent :title="title" closable>
      <NForm :model="form" label-placement="top">
        <div class="flex gap-3">
          <NFormItem label="Icon" class="w-80px">
            <NInput v-model:value="form.icon" placeholder="Emoji" />
          </NFormItem>
          <NFormItem label="Name" class="flex-1">
            <NInput v-model:value="form.name" placeholder="Agent name" />
          </NFormItem>
        </div>

        <NFormItem label="Description">
          <NInput v-model:value="form.description" type="textarea" :rows="2" placeholder="What does this agent do?" />
        </NFormItem>

        <div class="flex gap-3">
          <NFormItem label="Provider" class="flex-1">
            <NSelect v-model:value="form.providerId" :options="providerOptions" placeholder="Select provider" />
          </NFormItem>
          <NFormItem label="Model" class="flex-1">
            <NSelect
              v-model:value="form.modelName"
              :options="modelOptions"
              :disabled="!form.providerId"
              placeholder="Select model"
            />
          </NFormItem>
        </div>

        <NFormItem label="System Prompt">
          <NInput
            v-model:value="form.systemPrompt"
            type="textarea"
            :rows="6"
            placeholder="System instructions for this agent..."
          />
        </NFormItem>

        <NFormItem label="Tools">
          <NSelect
            v-model:value="form.enabledTools"
            :options="toolOptions"
            multiple
            placeholder="Select tools to enable"
          />
        </NFormItem>

        <NCollapse>
          <NCollapseItem title="Advanced Parameters" name="params">
            <div class="flex gap-3">
              <NFormItem label="Temperature" class="flex-1">
                <NInputNumber v-model:value="form.temperature" :min="0" :max="2" :step="0.1" class="w-full" />
              </NFormItem>
              <NFormItem label="Top P" class="flex-1">
                <NInputNumber v-model:value="form.topP" :min="0" :max="1" :step="0.1" class="w-full" />
              </NFormItem>
            </div>
            <NFormItem label="Max Tokens">
              <NInputNumber v-model:value="form.maxTokens" :min="1" :max="128000" :step="512" class="w-full" />
            </NFormItem>
          </NCollapseItem>
        </NCollapse>
      </NForm>

      <template #footer>
        <div class="flex items-center justify-between w-full">
          <div class="flex gap-2">
            <NButton v-if="isEdit" type="error" ghost @click="handleDelete">Delete</NButton>
            <NButton v-if="isEdit" @click="handleDuplicate" :loading="saving">Duplicate</NButton>
          </div>
          <NButton type="primary" :loading="saving" @click="handleSubmit">
            {{ isEdit ? 'Update' : 'Create' }}
          </NButton>
        </div>
      </template>
    </NDrawerContent>
  </NDrawer>
</template>
