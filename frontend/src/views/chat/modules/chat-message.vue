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
  <!-- User message: right-aligned bubble -->
  <div v-if="msg.role === 'user'" class="msg-row msg-user">
    <div class="user-bubble">
      <div class="text-14px whitespace-pre-wrap">{{ content }}</div>
    </div>
  </div>

  <!-- Assistant message: left-aligned full width -->
  <div v-else class="msg-row msg-assistant">
    <div class="assistant-header">
      <div class="assistant-avatar">
        <SystemLogo class="text-14px" />
      </div>
      <span class="text-13px font-600">My RAG Agent</span>
    </div>

    <div class="assistant-body">
      <NText v-if="msg.status === 'pending'">
        <icon-eos-icons:three-dots-loading class="text-24px text-#a1a1aa" />
      </NText>
      <NText v-else-if="msg.status === 'error'" class="text-13px text-#ef4444 italic">
        Server busy, please try again later
      </NText>

      <!-- Tool calls -->
      <div v-if="msg.toolCalls && msg.toolCalls.length > 0" class="mb-3">
        <NCollapse :default-expanded-names="[]" arrow-placement="left">
          <NCollapseItem v-for="tc in msg.toolCalls" :key="tc.toolCallId" :name="tc.toolCallId">
            <template #header>
              <div class="flex items-center gap-2">
                <icon-eos-icons:loading v-if="tc.status === 'pending'" class="text-13px text-#a1a1aa" />
                <icon-ic-round-check-circle v-else-if="tc.status === 'success'" class="text-13px text-#22c55e" />
                <icon-ic-round-error v-else class="text-13px text-#ef4444" />
                <span class="text-12px font-500">{{ tc.displayName || tc.toolName }}</span>
                <NTag v-if="tc.status !== 'pending'" :type="toolStatusTag(tc.status)" size="small" round>
                  {{ toolStatusLabel(tc.status) }}
                  <span v-if="tc.durationMs" class="ml-1 op-70">{{ tc.durationMs }}ms</span>
                </NTag>
              </div>
            </template>
            <div class="text-12px">
              <div v-if="tc.arguments" class="mb-2">
                <div class="mb-1 text-11px font-500 op-50">Arguments</div>
                <NCode :code="formatArgs(tc.arguments)" language="json" />
              </div>
              <div v-if="tc.result">
                <div class="mb-1 text-11px font-500 op-50">Result</div>
                <NCode :code="tc.result" language="text" word-wrap />
              </div>
            </div>
          </NCollapseItem>
        </NCollapse>
      </div>

      <div v-if="msg.content" class="assistant-content" @click="handleContentClick">
        <VueMarkdownIt :content="content" />
      </div>

      <!-- Actions -->
      <div class="message-actions">
        <button class="action-btn" @click="handleCopy(msg.content)">
          <icon-mynaui:copy class="text-14px" />
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.msg-row {
  padding: 16px 0;
}

.msg-row + .msg-row {
  border-top: 1px solid #f4f4f5;
}

:root.dark .msg-row + .msg-row {
  border-top-color: #27272a;
}

/* --- User message --- */
.msg-user {
  display: flex;
  justify-content: flex-end;
}

.user-bubble {
  max-width: 75%;
  padding: 12px 16px;
  border-radius: 18px 18px 4px 18px;
  background: #f4f4f5;
  color: #18181b;
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
}

:root.dark .user-bubble {
  background: #27272a;
  color: #fafafa;
}

/* --- Assistant message --- */
.msg-assistant {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

.assistant-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  color: #18181b;
}

:root.dark .assistant-header {
  color: #fafafa;
}

.assistant-avatar {
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  background: #18181b;
  color: #fafafa;
  flex-shrink: 0;
}

:root.dark .assistant-avatar {
  background: #3f3f46;
  color: #fafafa;
}

.assistant-body {
  width: 100%;
  padding-left: 36px;
  font-size: 14px;
  line-height: 1.75;
  color: #18181b;
}

:root.dark .assistant-body {
  color: #e4e4e7;
}

.assistant-content {
  word-break: break-word;
}

.message-actions {
  margin-top: 8px;
  opacity: 0;
  transition: opacity 0.15s ease;
}

.msg-assistant:hover .message-actions {
  opacity: 1;
}

.action-btn {
  width: 28px;
  height: 28px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: #a1a1aa;
  cursor: pointer;
  transition: all 0.15s ease;
}

.action-btn:hover {
  background: #f4f4f5;
  color: #18181b;
}

:root.dark .action-btn:hover {
  background: #27272a;
  color: #fafafa;
}

:deep(.source-file-link) {
  color: #18181b;
  text-decoration: underline;
  text-underline-offset: 2px;
  cursor: pointer;
  transition: opacity 0.15s;
}

:root.dark :deep(.source-file-link) {
  color: #fafafa;
}

:deep(.source-file-link):hover {
  opacity: 0.7;
}
</style>
