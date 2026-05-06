<script setup lang="ts">
import { VueMarkdownIt } from 'vue-markdown-shiki';
import { formatDate } from '@/utils/common';
defineOptions({ name: 'ChatMessage' });

const props = defineProps<{ msg: Api.Chat.Message }>();

const authStore = useAuthStore();

function handleCopy(content: string) {
  navigator.clipboard.writeText(content);
  window.$message?.success('Copied');
}

const chatStore = useChatStore();

const sourceFiles = ref<Array<{ fileName: string; id: string }>>([]);

function processSourceLinks(text: string): string {
  const sourcePattern = /\(来源#(\d+):\s*([^)]+)\)/g;

  return text.replace(sourcePattern, (_match, sourceNum, fileName) => {
    const linkClass = 'source-file-link';
    const encodedFileName = encodeURIComponent(fileName.trim());
    const fileId = `source-file-${sourceFiles.value.length}`;

    sourceFiles.value.push({
      fileName: encodedFileName,
      id: fileId
    });

    return `(来源#${sourceNum}: <span class="${linkClass}" data-file-id="${fileId}">${fileName}</span>)`;
  });
}

const content = computed(() => {
  chatStore.scrollToBottom?.();
  const rawContent = props.msg.content ?? '';

  if (props.msg.role === 'assistant') {
    return processSourceLinks(rawContent);
  }

  return rawContent;
});

function handleContentClick(event: MouseEvent) {
  const target = event.target as HTMLElement;

  if (target.classList.contains('source-file-link')) {
    const fileId = target.getAttribute('data-file-id');
    if (fileId) {
      const file = sourceFiles.value.find(f => f.id === fileId);
      if (file) {
        handleSourceFileClick(file.fileName);
      }
    }
  }
}

async function handleSourceFileClick(fileName: string) {
  const decodedFileName = decodeURIComponent(fileName);

  try {
    window.$message?.loading(`Fetching download link: ${decodedFileName}`, {
      duration: 0,
      closable: false
    });

    const { error, data } = await request<Api.Document.DownloadResponse>({
      url: 'documents/download',
      params: {
        fileName: decodedFileName,
        token: authStore.token
      },
      baseURL: '/proxy-api'
    });

    window.$message?.destroyAll();

    if (error) {
      window.$message?.error(`Download failed: ${error.response?.data?.message || 'Unknown error'}`);
      return;
    }

    if (data?.downloadUrl) {
      window.open(data.downloadUrl, '_blank');
      window.$message?.success(`Download link opened: ${decodedFileName}`);
    } else {
      window.$message?.error('Failed to get download link');
    }
  } catch (err) {
    window.$message?.destroyAll();
    window.$message?.error(`Download failed: ${decodedFileName}`);
  }
}

function toolStatusTag(status: string) {
  const map: Record<string, 'success' | 'error' | 'warning' | 'default'> = {
    success: 'success',
    error: 'error',
    permission_denied: 'warning',
    pending: 'default'
  };
  return map[status] || 'default';
}

function toolStatusLabel(status: string) {
  const map: Record<string, string> = {
    success: 'Done',
    error: 'Error',
    permission_denied: 'Denied',
    pending: 'Running...'
  };
  return map[status] || status;
}

function formatArgs(args: any) {
  if (!args) return '';
  if (typeof args === 'string') return args;
  try {
    return JSON.stringify(args, null, 2);
  } catch {
    return String(args);
  }
}
</script>

<template>
  <div class="mb-8 flex-col gap-2">
    <div v-if="msg.role === 'user'" class="flex items-center gap-4">
      <NAvatar class="bg-success">
        <SvgIcon icon="ph:user-circle" class="text-icon-large color-white" />
      </NAvatar>
      <div class="flex-col gap-1">
        <NText class="text-4 font-bold">{{ authStore.userInfo.username }}</NText>
        <NText class="text-3 color-gray-500">{{ formatDate(msg.timestamp) }}</NText>
      </div>
    </div>
    <div v-else class="flex items-center gap-4">
      <NAvatar class="bg-primary">
        <SystemLogo class="text-6 text-white" />
      </NAvatar>
      <div class="flex-col gap-1">
        <NText class="text-4 font-bold">Assistant</NText>
        <NText class="text-3 color-gray-500">{{ formatDate(msg.timestamp) }}</NText>
      </div>
    </div>

    <NText v-if="msg.status === 'pending'">
      <icon-eos-icons:three-dots-loading class="ml-12 mt-2 text-8" />
    </NText>
    <NText v-else-if="msg.status === 'error'" class="ml-12 mt-2 italic">Server busy, please try again later</NText>

    <!-- Tool calls -->
    <div v-if="msg.toolCalls && msg.toolCalls.length > 0" class="ml-12 mt-2">
      <NCollapse :default-expanded-names="[]" arrow-placement="left">
        <NCollapseItem v-for="tc in msg.toolCalls" :key="tc.toolCallId" :name="tc.toolCallId">
          <template #header>
            <div class="flex items-center gap-2">
              <icon-eos-icons:loading v-if="tc.status === 'pending'" class="text-14px color-blue" />
              <icon-ic-round-check-circle v-else-if="tc.status === 'success'" class="text-14px color-green" />
              <icon-ic-round-error v-else class="text-14px color-red" />
              <span class="text-13px font-500">{{ tc.displayName || tc.toolName }}</span>
              <NTag v-if="tc.status !== 'pending'" :type="toolStatusTag(tc.status)" size="small" round>
                {{ toolStatusLabel(tc.status) }}
                <span v-if="tc.durationMs" class="ml-1 op-70">{{ tc.durationMs }}ms</span>
              </NTag>
            </div>
          </template>
          <div class="text-13px">
            <div v-if="tc.arguments" class="mb-2">
              <div class="mb-1 text-12px font-500 op-60">Arguments</div>
              <NCode :code="formatArgs(tc.arguments)" language="json" />
            </div>
            <div v-if="tc.result">
              <div class="mb-1 text-12px font-500 op-60">Result</div>
              <NCode :code="tc.result" language="text" word-wrap />
            </div>
          </div>
        </NCollapseItem>
      </NCollapse>
    </div>

    <div v-if="msg.role === 'assistant' && msg.content" class="mt-2 pl-12" @click="handleContentClick">
      <VueMarkdownIt :content="content" />
    </div>
    <NText v-else-if="msg.role === 'user'" class="ml-12 mt-2 text-4">{{ content }}</NText>

    <NDivider class="ml-12 w-[calc(100%-3rem)] mb-0! mt-2!" />
    <div class="ml-12 flex gap-4">
      <NButton quaternary @click="handleCopy(msg.content)">
        <template #icon>
          <icon-mynaui:copy />
        </template>
      </NButton>
    </div>
  </div>
</template>

<style scoped lang="scss">
:deep(.source-file-link) {
  color: #1890ff;
  cursor: pointer;
  text-decoration: underline;
  transition: color 0.2s;

  &:hover {
    color: #40a9ff;
    text-decoration: none;
  }

  &:active {
    color: #096dd9;
  }
}
</style>
