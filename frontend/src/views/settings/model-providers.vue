<script setup lang="ts">
const agentStore = useAgentStore();
const { providers } = storeToRefs(agentStore);

const showForm = ref(false);
const editingProvider = ref<Api.Agent.ModelProvider | null>(null);
const testingId = ref<number | null>(null);

const defaultForm = (): Api.Agent.ModelProviderPayload => ({
  name: '',
  protocol: 'OPENAI',
  baseUrl: '',
  apiKey: '',
  models: [{ name: '', displayName: '' }],
  enabled: true
});

const form = ref<Api.Agent.ModelProviderPayload>(defaultForm());
const saving = ref(false);

const isEdit = computed(() => !!editingProvider.value);

function handleAdd() {
  editingProvider.value = null;
  form.value = defaultForm();
  showForm.value = true;
}

function handleEdit(provider: Api.Agent.ModelProvider) {
  editingProvider.value = provider;
  form.value = {
    name: provider.name,
    protocol: provider.protocol,
    baseUrl: provider.baseUrl,
    apiKey: '',
    models: provider.models?.length ? [...provider.models] : [{ name: '', displayName: '' }],
    enabled: provider.enabled
  };
  showForm.value = true;
}

function addModel() {
  if (!form.value.models) form.value.models = [];
  form.value.models.push({ name: '', displayName: '' });
}

function removeModel(index: number) {
  form.value.models?.splice(index, 1);
}

async function handleSubmit() {
  if (!form.value.name?.trim()) {
    window.$message?.warning('Please enter provider name');
    return;
  }
  if (!form.value.baseUrl?.trim()) {
    window.$message?.warning('Please enter base URL');
    return;
  }

  const payload = { ...form.value };
  payload.models = payload.models?.filter(m => m.name?.trim());
  if (!payload.apiKey) delete payload.apiKey;

  saving.value = true;
  let result;
  if (isEdit.value && editingProvider.value) {
    result = await agentStore.updateProvider(editingProvider.value.id, payload);
  } else {
    result = await agentStore.createProvider(payload);
  }
  saving.value = false;

  if (!result.error) {
    window.$message?.success(isEdit.value ? 'Provider updated' : 'Provider created');
    showForm.value = false;
  }
}

async function handleDelete(provider: Api.Agent.ModelProvider) {
  window.$dialog?.warning({
    title: 'Delete Provider',
    content: `Are you sure you want to delete "${provider.name}"?`,
    positiveText: 'Delete',
    negativeText: 'Cancel',
    async onPositiveClick() {
      const { error } = await agentStore.deleteProvider(provider.id);
      if (!error) window.$message?.success('Provider deleted');
    }
  });
}

async function handleTest(provider: Api.Agent.ModelProvider) {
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

const protocolOptions = [
  { label: 'OpenAI Compatible', value: 'OPENAI' },
  { label: 'Anthropic', value: 'ANTHROPIC' }
];

onMounted(() => {
  agentStore.loadProviders();
});
</script>

<template>
  <div class="p-6">
    <div class="mb-6 flex items-center justify-between">
      <div>
        <h2 class="text-20px font-600 text-#111827 dark:text-#f9fafb">Model Providers</h2>
        <p class="mt-1 text-14px text-#6b7280">Manage your AI model provider configurations</p>
      </div>
      <NButton type="primary" @click="handleAdd">
        <template #icon>
          <icon-ic-round-add />
        </template>
        Add Provider
      </NButton>
    </div>

    <!-- Provider list -->
    <div class="grid grid-cols-1 gap-4 lg:grid-cols-2">
      <NCard v-for="provider in providers" :key="provider.id" hoverable>
        <div class="flex items-start justify-between">
          <div class="min-w-0 flex-1">
            <div class="flex items-center gap-2">
              <span class="text-16px font-600">{{ provider.name }}</span>
              <NTag :type="provider.enabled ? 'success' : 'default'" size="small" round>
                {{ provider.enabled ? 'Active' : 'Disabled' }}
              </NTag>
              <NTag size="small">{{ provider.protocol }}</NTag>
            </div>
            <div class="mt-2 text-13px text-#6b7280 dark:text-#9ca3af">
              {{ provider.baseUrl }}
            </div>
            <div v-if="provider.models?.length" class="mt-2 flex flex-wrap gap-1">
              <NTag v-for="model in provider.models" :key="model.name" size="small" round>
                {{ model.displayName || model.name }}
              </NTag>
            </div>
            <div v-if="provider.apiKeyMasked" class="mt-2 text-12px op-50">
              API Key: {{ provider.apiKeyMasked }}
            </div>
          </div>
        </div>
        <template #action>
          <div class="flex justify-end gap-2">
            <NButton size="small" :loading="testingId === provider.id" @click="handleTest(provider)">
              Test
            </NButton>
            <NButton size="small" @click="handleEdit(provider)">Edit</NButton>
            <NButton size="small" type="error" ghost @click="handleDelete(provider)">Delete</NButton>
          </div>
        </template>
      </NCard>
    </div>

    <NEmpty v-if="!providers.length" description="No providers configured" class="mt-20">
      <template #extra>
        <NButton type="primary" @click="handleAdd">Add your first provider</NButton>
      </template>
    </NEmpty>

    <!-- Form drawer -->
    <NDrawer v-model:show="showForm" :width="480" placement="right">
      <NDrawerContent :title="isEdit ? 'Edit Provider' : 'New Provider'" closable>
        <NForm :model="form" label-placement="top">
          <NFormItem label="Name">
            <NInput v-model:value="form.name" placeholder="e.g. My OpenAI" />
          </NFormItem>

          <NFormItem label="Protocol">
            <NSelect v-model:value="form.protocol" :options="protocolOptions" />
          </NFormItem>

          <NFormItem label="Base URL">
            <NInput v-model:value="form.baseUrl" placeholder="https://api.openai.com/v1" />
          </NFormItem>

          <NFormItem :label="isEdit ? 'API Key (leave empty to keep current)' : 'API Key'">
            <NInput
              v-model:value="form.apiKey"
              type="password"
              show-password-on="click"
              :placeholder="isEdit ? 'Leave empty to keep current key' : 'sk-...'"
            />
          </NFormItem>

          <NFormItem label="Models">
            <div class="w-full flex flex-col gap-2">
              <div v-for="(model, index) in form.models" :key="index" class="flex items-center gap-2">
                <NInput v-model:value="model.name" placeholder="Model ID (e.g. gpt-4o)" class="flex-1" />
                <NInput v-model:value="model.displayName" placeholder="Display name" class="flex-1" />
                <NButton quaternary @click="removeModel(index)">
                  <template #icon>
                    <icon-ic-round-close class="text-14px" />
                  </template>
                </NButton>
              </div>
              <NButton dashed block @click="addModel">
                <template #icon>
                  <icon-ic-round-add />
                </template>
                Add Model
              </NButton>
            </div>
          </NFormItem>

          <NFormItem label="Enabled">
            <NSwitch v-model:value="form.enabled" />
          </NFormItem>
        </NForm>

        <template #footer>
          <NButton type="primary" :loading="saving" @click="handleSubmit">
            {{ isEdit ? 'Update' : 'Create' }}
          </NButton>
        </template>
      </NDrawerContent>
    </NDrawer>
  </div>
</template>
