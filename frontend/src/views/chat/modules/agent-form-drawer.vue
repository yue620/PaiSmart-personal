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

// --- Provider management ---
const showProviderModal = ref(false);
const editingProvider = ref<Api.Agent.ModelProvider | null>(null);
const providerSaving = ref(false);
const testingId = ref<number | null>(null);

const defaultProviderForm = (): Api.Agent.ModelProviderPayload => ({
  name: '',
  protocol: 'OPENAI',
  baseUrl: '',
  apiKey: '',
  models: [{ name: '', displayName: '' }],
  enabled: true
});

const providerForm = ref<Api.Agent.ModelProviderPayload>(defaultProviderForm());
const isProviderEdit = computed(() => !!editingProvider.value);

const protocolOptions = [
  { label: 'OpenAI Compatible', value: 'OPENAI' },
  { label: 'Anthropic', value: 'ANTHROPIC' }
];

function openProviderManager() {
  editingProvider.value = null;
  providerForm.value = defaultProviderForm();
  showProviderModal.value = true;
}

function editProvider(provider: Api.Agent.ModelProvider) {
  editingProvider.value = provider;
  providerForm.value = {
    name: provider.name,
    protocol: provider.protocol,
    baseUrl: provider.baseUrl,
    apiKey: '',
    models: provider.models?.length ? [...provider.models] : [{ name: '', displayName: '' }],
    enabled: provider.enabled
  };
  showProviderModal.value = true;
}

function addProviderModel() {
  if (!providerForm.value.models) providerForm.value.models = [];
  providerForm.value.models.push({ name: '', displayName: '' });
}

function removeProviderModel(index: number) {
  providerForm.value.models?.splice(index, 1);
}

async function handleProviderSubmit() {
  if (!providerForm.value.name?.trim()) {
    window.$message?.warning('Please enter provider name');
    return;
  }
  if (!providerForm.value.baseUrl?.trim()) {
    window.$message?.warning('Please enter base URL');
    return;
  }

  const payload = { ...providerForm.value };
  payload.models = payload.models?.filter(m => m.name?.trim());
  if (!payload.apiKey) delete payload.apiKey;

  providerSaving.value = true;
  let result;
  if (isProviderEdit.value && editingProvider.value) {
    result = await agentStore.updateProvider(editingProvider.value.id, payload);
  } else {
    result = await agentStore.createProvider(payload);
  }
  providerSaving.value = false;

  if (!result.error) {
    window.$message?.success(isProviderEdit.value ? 'Provider updated' : 'Provider created');
    if (result.data && !isProviderEdit.value) {
      form.value.providerId = result.data.id;
    }
    showProviderModal.value = false;
  }
}

async function handleProviderDelete(provider: Api.Agent.ModelProvider) {
  window.$dialog?.warning({
    title: 'Delete Provider',
    content: `Delete "${provider.name}"?`,
    positiveText: 'Delete',
    negativeText: 'Cancel',
    async onPositiveClick() {
      const { error } = await agentStore.deleteProvider(provider.id);
      if (!error) {
        window.$message?.success('Provider deleted');
        if (form.value.providerId === provider.id) {
          form.value.providerId = undefined;
          form.value.modelName = '';
        }
      }
    }
  });
}

async function handleProviderTest(provider: Api.Agent.ModelProvider) {
  testingId.value = provider.id;
  const { error, data } = await agentStore.testProvider(provider.id);
  testingId.value = null;
  if (error) {
    window.$message?.error('Connection test failed');
  } else if (data?.success) {
    window.$message?.success(`Connected! Latency: ${data.latencyMs}ms`);
  } else {
    window.$message?.warning(data?.message || 'Test failed');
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

        <!-- Provider with manage button -->
        <div class="flex gap-3">
          <NFormItem class="flex-1">
            <template #label>
              <div class="flex items-center justify-between w-full">
                <span>Provider</span>
                <NButton text type="primary" size="tiny" @click="openProviderManager">
                  <template #icon>
                    <icon-ic-round-settings class="text-12px" />
                  </template>
                  Manage
                </NButton>
              </div>
            </template>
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

  <!-- Provider Management Modal -->
  <NModal v-model:show="showProviderModal" preset="card" :title="isProviderEdit ? 'Edit Provider' : 'Manage Providers'" style="width: 600px; max-width: 90vw">
    <!-- Existing providers list -->
    <div v-if="!isProviderEdit" class="mb-4">
      <div v-if="agentStore.providers.length > 0" class="flex flex-col gap-2 mb-4">
        <div
          v-for="p in agentStore.providers"
          :key="p.id"
          class="flex items-center justify-between rounded-lg border border-#e5e7eb p-3 dark:border-#374151"
        >
          <div class="min-w-0 flex-1">
            <div class="flex items-center gap-2">
              <span class="font-500">{{ p.name }}</span>
              <NTag size="small" :type="p.enabled ? 'success' : 'default'" round>
                {{ p.enabled ? 'Active' : 'Off' }}
              </NTag>
              <NTag size="small">{{ p.protocol }}</NTag>
            </div>
            <div class="mt-1 text-12px op-50 truncate">{{ p.baseUrl }}</div>
          </div>
          <div class="flex gap-1 ml-2 flex-shrink-0">
            <NButton size="tiny" :loading="testingId === p.id" @click="handleProviderTest(p)">Test</NButton>
            <NButton size="tiny" @click="editProvider(p)">Edit</NButton>
            <NButton size="tiny" type="error" ghost @click="handleProviderDelete(p)">
              <template #icon><icon-ic-round-close class="text-12px" /></template>
            </NButton>
          </div>
        </div>
      </div>
      <NEmpty v-else description="No providers yet" class="mb-4" />

      <NDivider class="my-2!" />
      <div class="text-15px font-600 mb-3">Add New Provider</div>
    </div>

    <!-- Provider form -->
    <NForm :model="providerForm" label-placement="top">
      <NFormItem label="Name">
        <NInput v-model:value="providerForm.name" placeholder="e.g. My OpenAI" />
      </NFormItem>

      <div class="flex gap-3">
        <NFormItem label="Protocol" class="w-200px">
          <NSelect v-model:value="providerForm.protocol" :options="protocolOptions" />
        </NFormItem>
        <NFormItem label="Base URL" class="flex-1">
          <NInput v-model:value="providerForm.baseUrl" placeholder="https://api.openai.com/v1" />
        </NFormItem>
      </div>

      <NFormItem :label="isProviderEdit ? 'API Key (leave empty to keep)' : 'API Key'">
        <NInput
          v-model:value="providerForm.apiKey"
          type="password"
          show-password-on="click"
          :placeholder="isProviderEdit ? '******' : 'sk-...'"
        />
      </NFormItem>

      <NFormItem label="Models">
        <div class="w-full flex flex-col gap-2">
          <div v-for="(model, index) in providerForm.models" :key="index" class="flex items-center gap-2">
            <NInput v-model:value="model.name" placeholder="Model ID (e.g. gpt-4o)" class="flex-1" />
            <NInput v-model:value="model.displayName" placeholder="Display name" class="flex-1" />
            <NButton quaternary size="small" @click="removeProviderModel(index)">
              <template #icon><icon-ic-round-close class="text-14px" /></template>
            </NButton>
          </div>
          <NButton dashed block size="small" @click="addProviderModel">
            <template #icon><icon-ic-round-add /></template>
            Add Model
          </NButton>
        </div>
      </NFormItem>

      <NFormItem label="Enabled">
        <NSwitch v-model:value="providerForm.enabled" />
      </NFormItem>
    </NForm>

    <template #footer>
      <div class="flex justify-between w-full">
        <NButton v-if="isProviderEdit" @click="editingProvider = null">Back</NButton>
        <div v-else />
        <NButton type="primary" :loading="providerSaving" @click="handleProviderSubmit">
          {{ isProviderEdit ? 'Update' : 'Create' }}
        </NButton>
      </div>
    </template>
  </NModal>
</template>