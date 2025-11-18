import { useWebSocket } from '@vueuse/core';

export const useChatStore = defineStore(SetupStoreId.Chat, () => {
  const conversationId = ref<string>('');
  const input = ref<Api.Chat.Input>({ message: '' });
  const list = ref<Api.Chat.Message[]>([]);

  // 🔥 新增：会话管理状态
  const conversations = ref<Api.Chat.Conversation[]>([]);
  const searchKeyword = ref<string>('');

  const store = useAuthStore();

  const {
    status: wsStatus,
    data: wsData,
    send: wsSend,
    open: wsOpen,
    close: wsClose
  } = useWebSocket(`/proxy-ws/chat/${store.token}`, {
    autoReconnect: true
  });

  const scrollToBottom = ref<null | (() => void)>(null);

  // 🔥 新增：创建新会话（立即生成 UUID）
  const createNewConversation = () => {
    conversationId.value = crypto.randomUUID();
    list.value = [];
    input.value.message = '';

    // 🔥 乐观UI更新：立即在会话列表中添加临时条目
    const newConversation: Api.Chat.Conversation = {
      conversationId: conversationId.value,
      title: '新对话',
      lastUpdate: new Date().toISOString()
    };

    // 添加到列表开头（最新的在最上面）
    conversations.value.unshift(newConversation);

    console.log('✅ 新会话已创建并添加到列表:', conversationId.value);
  };

  // 🔥 新增：加载会话列表
  const loadConversations = async () => {
    console.log('🔍 开始加载会话列表...');

    const { error, data } = await request<Api.Chat.Conversation[]>({
      url: 'chat/list',
      baseURL: 'proxy-api'
    });

    console.log('🔍 API 响应 - error:', error);
    console.log('🔍 API 响应 - data:', data);
    console.log('🔍 data 是数组吗?', Array.isArray(data));

    if (!error && data) {
      // 🔥 修复：request 已经自动解包，data 直接就是数组
      conversations.value = data;
      console.log('✅ 会话列表已更新，数量:', conversations.value.length);
      console.log('✅ 会话数据:', conversations.value);
    } else {
      console.error('❌ 加载会话列表失败:', error);
    }
  };

  // 🔥 新增：切换会话
  const switchConversation = (id: string) => {
    conversationId.value = id;
    list.value = []; // 清空当前消息列表，触发 chat-list 重新加载
  };

  // 🔥 新增：搜索会话（计算属性）
  const filteredConversations = computed(() => {
    if (!searchKeyword.value) return conversations.value;
    const keyword = searchKeyword.value.toLowerCase();
    return conversations.value.filter(conv => conv.title?.toLowerCase().includes(keyword));
  });

  return {
    input,
    conversationId,
    list,
    wsStatus,
    wsData,
    wsSend,
    wsOpen,
    wsClose,
    scrollToBottom,
    // 🔥 新增导出
    conversations,
    searchKeyword,
    createNewConversation,
    loadConversations,
    switchConversation,
    filteredConversations
  };
});
