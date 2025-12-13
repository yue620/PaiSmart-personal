毕设论文草稿目录:

摘要
Abstract
目录
第一章 绪论

1.1 研究背景与意义
1.2 国内外研究现状
1.2.1 大语言模型与对话系统研究现状
1.2.2 检索增强生成（RAG）相关研究现状
1.2.3 向量检索与知识库构建研究现状
1.3 本文主要研究内容与创新点
1.4 论文结构安排

第二章 相关理论基础

2.1 预训练大语言模型与 Transformer 基础
2.1.1 Transformer 模型结构
2.1.2 自注意力机制与位置编码
2.2 文本表示与嵌入技术
2.2.1 词向量与句向量
2.2.2 Text Embedding 模型原理
2.3 向量检索与 Elasticsearch 基础
2.3.1 向量相似度度量
2.3.2 近似最近邻检索与 ES 向量检索
2.4 检索增强生成（RAG）框架
2.4.1 RAG 基本流程
2.4.2 RAG 的优势与局限
2.5 大模型幻觉与长上下文问题概述
2.6 本章小结

第三章 基于 RAG 的对话系统总体设计

3.1 系统需求分析
3.1.1 功能需求
3.1.2 性能与非功能需求
3.2 系统总体架构设计
3.2.1 前端展示层
3.2.2 后端服务层
3.2.3 模型服务与 RAG 推理层
3.2.4 数据存储与日志模块
3.3 对话流程设计
3.3.1 用户请求处理流程
3.3.2 检索与重排序流程
3.3.3 上下文构造与 Prompt 设计
3.4 关键技术方案选择
3.4.1 大模型与接口选型
3.4.2 Embedding 模型选型
3.4.3 Elasticsearch 索引方案
3.5 本章小结

第四章 知识库构建与索引设计

4.1 知识库数据模型与多租户元数据
4.1.1 文档对象与Chunk对象的逻辑定义
4.1.2 元数据字段设计（tenant/user、org_tag、is_public、vectorization_status等）

4.2 文档采集与解析流水线（Apache Tika）
4.2.1 多格式解析策略（PDF/Word/Markdown）
4.2.2 清洗与结构化保留

4.3 中文切分与语义Chunk构建（HanLP）
4.3.1 HanLP分词在Chunk中的作用
4.3.2 Chunk构建策略（512字符上限、重叠策略、parent-chunk聚合）
4.3.3 Chunk质量控制（过短/过长片段处理、噪声过滤）

4.4 向量化流程设计（外部 Embedding API，2048维）
4.4.1 向量化输入构造与吞吐控制
4.4.2 向量化状态机设计（0待处理、1纯文本模式、2完全向量化、3处理失败）

4.5 向量化补偿服务设计（VectorizationCompensationService）
4.5.1 定时任务与参数配置（cron、batchSize、maxRetry）
4.5.2 失败重试与幂等写入
4.5.3 可观测性与运维策略

4.6 Elasticsearch 索引设计（knowledge_base）
4.6.1 索引映射（Mapping）与字段类型
4.6.2 HNSW 参数与距离度量（cosine相似度）
4.6.3 写入与更新策略

4.7 权限模型与检索侧过滤设计
4.7.1 权限数据结构（users.org_tags ↔ organization_tags ↔ file_upload）
4.7.2 层级标签展开与缓存（OrgTagCacheService + Redis）
4.7.3 三层权限过滤逻辑（用户本人/公开文档/组织层级标签）
4.7.4 "过滤前移到KNN阶段"的必要性与影响

4.8 混合检索策略与候选集构建
4.8.1 KNN候选召回策略（topK*30 + 权限过滤）
4.8.2 BM25 重排序融合
4.8.3 返回证据片段组织

4.9 本章小结

第五章 对话系统的实现

5.1 系统开发环境与技术选型
5.1.1 后端技术栈（Spring Boot、Kafka、MySQL、Redis、ES）
5.1.2 前端技术栈（Vue 3、TypeScript、Pinia）

5.2 多会话聊天架构与数据存储
5.2.1 单用户多会话的数据模型
5.2.2 Redis + MySQL 双层存储一致性（write-through）
5.2.3 会话历史查询与分页（ConversationRepository）

5.3 会话摘要与上下文管理
5.3.1 摘要触发策略与更新频率
5.3.2 上下文拼接策略（最近N轮 + 摘要 + 检索证据）
5.3.3 摘要一致性与恢复策略（Redis失效从MySQL恢复）

5.4 异步生成对话标题机制
5.4.1 触发条件与任务去重
5.4.2 异步执行与失败降级

5.5 权限感知检索实现
5.5.1 OrgTag展开与Redis缓存调用流程
5.5.2 KNN阶段权限过滤的ES实现方式
5.5.3 候选集大小与重排序策略

5.6 RAG回答生成链路实现
5.6.1 Prompt模板与证据注入
5.6.2 空上下文与拒答策略
5.6.3 流式输出与用户体验

5.7 前端界面设计与实现
5.7.1 对话界面交互设计
5.7.2 上下文展示与引用标注
5.7.3 文档管理页面

5.8 异常处理与系统降级
5.8.1 向量化未完成的降级（纯文本模式）
5.8.2 外部API故障处理

5.9 日志记录与可观测性
5.9.1 结构化日志设计
5.9.2 关键指标监控

5.10 本章小结

第六章 实验与评估

6.1 实验目标与研究问题

6.2 实验环境与配置
6.2.1 硬件与软件环境
6.2.2 系统参数配置（ES、HNSW、chunk-size等）

6.3 数据集构建与标注
6.3.1 文档集合与租户/权限分布
6.3.2 测试问题集构建
6.3.3 标注口径（标准答案、证据片段）

6.4 评测指标
6.4.1 检索指标（Recall@K、MRR、nDCG）
6.4.2 端到端问答指标（正确性/可追溯性）
6.4.3 权限安全指标（越权召回率、越权引用率）
6.4.4 系统性能指标（p95延迟、缓存命中率）

6.5 对比实验设计
6.5.1 权限过滤位置对比（KNN阶段 vs BM25阶段）
6.5.2 切分策略对比（HanLP vs 标点切分 vs 固定长度）
6.5.3 检索策略对比（仅向量 vs 仅BM25 vs 混合检索）

6.6 实验结果与分析
6.6.1 检索效果分析
6.6.2 问答质量分析
6.6.3 权限安全性验证
6.6.4 性能与可靠性分析

6.7 本章小结

第七章 总结与展望

7.1 工作总结

7.2 局限性分析

7.3 未来工作展望

参考文献
致谢


# 下面是毕设的系统设计
## 项目概述

PaiSmart（派聪明）是一个企业级 AI 知识库管理系统，采用 RAG（检索增强生成）技术，提供智能文档处理和检索能力。核心技术栈包括 Spring Boot 3.4.2、Vue 3、Elasticsearch 8.10.0、Kafka、Redis 和 MySQL。

## 常用开发命令

### 后端 (Spring Boot)
```bash
# 启动应用
mvn spring-boot:run

# 指定配置文件启动
mvn spring-boot:run -Dspring-boot.run.profiles=dev

# 构建
mvn clean package

# 运行测试
mvn test

# 运行单个测试类
mvn test -Dtest=ParseServiceTest

# 运行单个测试方法
mvn test -Dtest=ParseServiceTest#testChineseChunking
```

### 前端 (Vue 3 + TypeScript)
```bash
cd frontend

# 安装依赖
pnpm install

# 开发服务器
pnpm dev

# 生产构建
pnpm build

# 类型检查
pnpm typecheck

# 代码检查
pnpm lint
```

### Docker 服务启动
```bash
cd docs && docker-compose up -d
```

## 核心架构

### 数据摄取流程（异步处理链路）

```
UploadController.merge (文件合并完成)
    ↓ Kafka 事务性发送
FileProcessingConsumer (消费任务)
    ↓ 下载文件流
ParseService.parseAndSave (Tika解析 + HanLP分词)
    ↓ 写入 MySQL document_vectors 表
VectorizationService.vectorize (调用 Embedding API)
    ↓ 批量写入 ES
ElasticsearchService.bulkIndex
```

**关键设计点：**
- `document_vectors` 表作为中间层，先写 MySQL 后写 ES，支持失败重试和补偿
- Kafka 事务前缀 `file-upload-tx-`，确保消息可靠投递
- 固定退避重试策略：3秒间隔，最多4次，失败后进入死信队列 `file-processing-dlt`

### ES 向量存储补偿方案

通过 `file_upload.status` 字段标记文档处理状态，定时任务扫描未完成的文档进行重试：
- `0` - 上传中
- `1` - 上传完成，待解析
- `2` - 解析完成，待向量化
- `3` - 向量化完成
- `-1` - 处理失败

补偿流程：定时任务检查 status=2（解析完成但向量化未完成）的记录，从 `document_vectors` 表读取文本块重新调用向量化服务写入 ES。

### RAG 检索流程

```
WebSocket 连接 (ChatWebSocketHandler, JWT 验证)
    ↓
ChatHandler.processMessage
    ↓ 获取 Redis 会话历史
HybridSearchService.searchWithPermission
    ↓ EmbeddingClient 生成查询向量
    ↓ ES KNN 召回 + BM25 rescore + 权限过滤
DeepSeekClient.streamResponse (流式返回)
```

**混合检索策略：**
- KNN 向量召回：topK * 30 候选
- BM25 重排序：关键词匹配加权
- 三层权限过滤：用户本人 / 公开文档 / 组织层级标签

### 多租户权限模型

```
用户 (users.org_tags)
    ↓ 多对多
组织标签 (organization_tags，支持层级 parent_tag)
    ↓ 关联
文档 (file_upload.org_tag + is_public)
```

`OrgTagCacheService` 缓存用户有效标签到 Redis，检索时自动展开层级关系进行权限过滤。

## 关键配置

### Elasticsearch 索引
- 索引名：`knowledge_base`
- 向量维度：2048 (dense_vector, cosine 相似度)
- 分词器：IK（需安装 IK 插件）
- 映射文件：`src/main/resources/es-mappings/knowledge_base.json`
- 自动初始化：`EsIndexInitializer` 启动时检查并创建

### Kafka 主题
- 文件处理：`spring.kafka.topic.file-processing`
- 死信队列：`spring.kafka.topic.dlt`

### 环境变量
```yaml
# AI 服务
ai.deepseek.api-key: DeepSeek API 密钥
ai.embedding.api-key: Embedding 服务密钥

# JWT
jwt.secret-key: JWT 签名密钥

# 文件解析
file.parsing.chunk-size: 子切片大小（默认 512）
file.parsing.parent-chunk-size: 父块大小（默认 1MB）
```

## 数据库表结构

| 表名 | 用途 |
|------|------|
| `users` | 用户账户，含 org_tags 多组织关联 |
| `organization_tags` | 组织标签层级结构 |
| `file_upload` | 文件元数据，status 跟踪处理状态 |
| `chunk_info` | 分片上传临时记录 |
| `document_vectors` | 文本切片中间表，向量化补偿数据源 |

DDL 文件：`docs/databases/ddl.sql`

## 目录结构

### 后端核心路径
```
src/main/java/com/yizhaoqi/smartpai/
├── client/          # 外部 API 客户端 (DeepSeek, Embedding)
├── config/          # 配置类 (Kafka, ES, Security, WebSocket)
├── consumer/        # Kafka 消费者 (FileProcessingConsumer)
├── controller/      # REST 接口
├── handler/         # WebSocket 处理器 (ChatWebSocketHandler)
├── service/         # 业务逻辑
│   ├── ParseService.java           # 文档解析 + HanLP 分词
│   ├── VectorizationService.java   # 向量化处理
│   ├── HybridSearchService.java    # 混合检索
│   └── ChatHandler.java            # RAG 对话处理
└── repository/      # 数据访问层
```

### 前端核心路径
```
frontend/src/
├── service/         # API 调用封装
├── store/           # Pinia 状态管理
├── views/           # 页面组件
└── components/      # 通用组件
```

# 目前大概要引用的论文:

## 第一章 绪论

### 1.1 研究背景与意义

**适合引用：**

* **RAG 开山论文**

  * *Retrieval-Augmented Generation for Knowledge-Intensive NLP Tasks*（Lewis et al., 2020）
  * 写法：说明大模型仅靠参数知识有局限，RAG 把检索和生成结合，在知识密集任务上显著提升性能，从而说明做“基于 RAG 的知识库对话系统”有现实意义。

* **RAG for LLMs 综述**

  * *Retrieval-Augmented Generation for Large Language Models: A Survey*（Gao et al., 2023）
  * 写法：引用它来说明 RAG 在工业界、各领域应用很广，是当前增强 LLM 的主流方案之一，你的系统属于其中的一个工程实践。

* **幻觉综述**

  * *A Survey on Hallucination in Large Language Models*（Huang et al., 2023/24）
  * 写法：用来强调 LLM 幻觉问题严重，RAG 和知识库是缓解幻觉的重要方向，因此研究这个系统有可靠性上的意义。

---

### 1.2 国内外研究现状

#### 1.2.1 大语言模型与对话系统研究现状

**适合引用：**

* **长上下文能力与局限**

  * *Lost in the Middle: How Language Models Use Long Contexts*（Liu et al., 2023/2024）
  * *LooGLE: Can Long-Context Language Models Understand Long Contexts?*（Li et al., 2024）
  * 写法：说明尽管有长上下文 LLM，但实验表明模型对长上下文利用并不充分，尤其存在 “lost in the middle” 现象，这也是为什么单纯扩展上下文窗口还不够。

* **具体应用示例（可选，做 code / 工程应用时引用）**

  * *Using an LLM to Help With Code Understanding*（Nam et al., 2023）
  * 写法：当你介绍「基于 LLM 的对话助手在代码理解、知识问答等场景已经有应用」时可以举这个例子。

#### 1.2.2 检索增强生成（RAG）相关研究现状

**适合引用：**

* **基础 + 综述**

  * *Retrieval-Augmented Generation for Knowledge-Intensive NLP Tasks*（原始 RAG）
  * *Retrieval-Augmented Generation for Large Language Models: A Survey*（Gao et al.）
  * *A Survey on Retrieval-Augmented Text Generation for Large Language Models*（2024 RAG 综述，可以补充）
  * 写法：先用原始 RAG 论文介绍基本框架，再用两篇综述讲 RAG 的发展阶段（Naive / Advanced / Modular RAG），并指出当前热点问题（检索质量、鲁棒性、评测等）。

* **代表性改进方法**

  * *Self-RAG: Learning to Retrieve, Generate, and Critique through Self-Reflection*（Asai et al., 2023/ICLR 2024）
  * *LongRAG: Enhancing Retrieval-Augmented Generation with Long-context LLMs*（2024）
  * 写法：

    * Self-RAG：说明有工作让模型**自适应决定是否检索、如何评价检索结果**，解决“固定 top-k 拼接”的问题。
    * LongRAG：说明 RAG 和长上下文 LLM 结合的最新方向——利用长上下文 reader + 长检索单元提升复杂问题的处理能力。

#### 1.2.3 向量检索与知识库构建研究现状

**适合引用：**

* **向量检索 / ANN 基础**

  * *Efficient and robust approximate nearest neighbor search using Hierarchical Navigable Small World graphs*（HNSW 原始论文，可通过综述/博客找到）
  * Facebook **FAISS** 库的技术介绍（论文或官方文档）

* **Elasticsearch 向量检索**

  * Elasticsearch 官方 dense_vector / kNN 文档

写法：先讲传统倒排索引，再引出 ANN / 向量数据库在大规模语义检索中的作用，说明 ES 支持 dense vector 和 HNSW 索引，是你选型 ES 的依据。

---

### 1.3 本文主要研究内容与创新点

这里一般不额外引文，而是**回扣上面提到的工作**，指出：

* 相比 naive RAG（Lewis et al.），你的系统在切分策略、重排序或界面设计上有哪些改进；
* 与 Self-RAG、LongRAG 之类工作对比，你做到/没做到哪些点，可以简单提一句并引用对应论文。

---

## 第二章 相关理论基础

### 2.1 预训练大语言模型与 Transformer 基础

这里你会主引 **Attention Is All You Need** 之类（之前没细说，就不展开）。

### 2.2 文本表示与嵌入技术

可以轻微再提一次：

* RAG 原始论文中使用的 DPR / BART，作为典型的“dense embedding + generator”组合。

写法：说明“文本嵌入的一个重要应用就是构建 RAG 中的外部记忆索引”。

### 2.3 向量检索与 Elasticsearch 基础

**适合引用（比 1.2.3 更偏技术细节）：**

* HNSW 论文 & 相关技术解读
* FAISS 技术资料（作为通用 ANN 框架对比）
* Elasticsearch dense_vector 文档

写法：当你介绍“余弦相似度、内积、L2 距离”“HNSW 索引结构”“ES 中 dense_vector 字段如何配置”时分别加引用。

### 2.4 检索增强生成（RAG）框架

**2.4.1 RAG 基本流程**

* 重点放：

  * RAG 原始论文（Lewis et al., 2020）
  * RAG for LLMs 综述（Gao et al., 2023；或 2024 的 text-generation survey）

写法：画一张“检索器 → 生成器”的流程图，图注与文字里引用这些论文。

**2.4.2 RAG 的优势与局限**

* 优势部分：继续引用上面两篇 + LongRAG（强调长文档优势）
* 局限部分：

  * Self-RAG（指出固定检索策略的局限，Self-RAG 的自反思机制是改进之一）
  * Lost in the Middle + 长上下文综述（说明即便有长上下文，模型利用仍不完全）

### 2.5 大模型幻觉与长上下文问题概述

**适合引用：**

* 幻觉综述：*A Survey on Hallucination in LLMs*
* RAG 幻觉 & 评测综述：*Retrieval-Augmented Generation for Large Language Models: A Survey*（其中有一节专门讨论幻觉与评估）
* 长上下文相关：

  * *Lost in the Middle* + *A Comprehensive Survey on Long Context Language Modeling*

写法思路：

* 先定义 hallucination，引用幻觉综述。
* 再说明 RAG 能减轻但不能完全消除幻觉，可引用 RAG survey 中关于局限性的部分。
* 然后用 Lost in the Middle 和长上下文综述讲「长上下文并不能保证模型可靠使用全部知识」，为你后续采用“RAG + 合理切分”的方案做铺垫。

---

## 第三章 基于 RAG 的对话系统总体设计

这一章主要是你的方案，可以把相关工作以“对比设计”的方式**适当再引用**：

* **3.1 系统需求分析 / 3.2 总体架构设计**

  * 当你说明“系统采用典型的 RAG 架构，与 Lewis et al. 提出的 RAG 框架类似，但针对固定领域知识库进行了工程化设计”时，可以再引用 RAG 原始论文。

* **3.3.2 检索与重排序流程**

  * 如果你做了“段落重排序或多阶段检索”，可以用 LongRAG 作为参考对比（它强调 long retriever + long reader 的双视角）。
  * 若做了“按需要决定是否检索”之类，可以对比 Self-RAG 的自适应检索思想。

* **3.3.3 上下文构造与 Prompt 设计**

  * 这里可以顺带提 Lost in the Middle：你采用某种切分/排序，是为降低信息被夹在中间被忽略的风险。

* **3.4.2 Embedding 模型选型 / 3.4.3 ES 索引方案**

  * 再轻微引用 ES dense_vector、HNSW、FAISS 的文献，当成“工程选型的依据”。

---

## 第四章 知识库构建与索引设计

这一章主要支撑“向量检索 + ES”的技术路线：

* **4.2 文本预处理与切分策略**

  * 如果你强调切分长度与长上下文利用关系，可以引用 Lost in the Middle / LongRAG，说明为什么你选择某种 chunk 长度。

* **4.3 文本向量化与索引构建**

  * 引用：

    * RAG 原始论文里的 dense retriever 作为“embedding + ANN 索引”的典型组合。
    * HNSW / FAISS / ES dense_vector 文献，说明你具体实现的索引方案与主流做法一致。

---

## 第五章 对话系统的实现

这一章以工程实现为主，一般引用不多，但有两处可以自然用文献：

* **5.2.2 检索模块与 RAG 组合实现**

  * 在描述“本系统的推理路径与经典 RAG 框架一致/有所简化”时，再引用一次 Lewis et al. 和 RAG survey。

* **5.3 前端界面设计与实现**

  * 如果你前端做的是「对话式 IDE / 控制台」风格，可引用 *Using an LLM to Help With Code Understanding*，说明类似的“IDE 内嵌对话式助手”在代码理解领域被证明有效，你的系统在某种程度上借鉴了这种交互方式。

* **5.4 日志记录与错误处理机制**

  * 若你记录了检索结果、模型回答、人工标注，用于后续评估，可以在文字里戳一下 *Evaluation of Retrieval-Augmented Generation: A Survey*，说你的日志设计便于按照该文提出的指标框架来做评估。

---

## 结尾小提示

* **相关工作（第 1 章、2 章）里多放综述 + 代表作**：RAG 综述、幻觉综述、长上下文综述、Lost in the Middle、Self-RAG、LongRAG。
* **方法章节（第 3、4 章）里侧重“对比 + 设计理由”**：说明你的架构/切分/检索参数是如何借鉴这些论文、又做了哪些简化或工程化。
* **实现章节（第 5 章）里点到为止**：主要把“界面交互”和“评估/日志”与现有工作挂钩。
