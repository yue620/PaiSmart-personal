# RAG 系统评测方案设计

## 背景

当前论文（第六章）描述了完整的实验与评估内容，包括：
- 检索质量评估（Recall@10、Precision@10、MRR）
- 系统性能评估（端到端延迟、吞吐量）
- 可靠性评估（补偿机制有效性）
- 用户体验评估（问卷调查）

但实际系统中**尚未实现**这些评测功能，需要补充开发。

---

## 测试集构建方案对比

### 方案 A：基于已上传文档的自动问答对生成

**流程**：
```
上传文档 → LLM自动生成问题+答案 → 人工校验 → 形成测试集
```

**实现思路**：
1. 从 ES 中读取已入库的文档片段
2. 调用 LLM（如 DeepSeek）为每个片段生成 2-3 个问题
3. 同时生成参考答案
4. 人工抽检校验质量
5. 存入测试集表

**优点**：
- 测试数据与实际知识库一致
- 可以大批量自动生成
- 覆盖面广

**缺点**：
- LLM 生成的答案本身可能有幻觉
- 需要��工校验成本
- 生成质量依赖 Prompt 设计

**适用场景**：需要大规模测试集（500+条）时

---

### 方案 B：人工构建"黄金问答对"

**流程**：
```
选取关键文档片段 → 人工编写问题 → 标注正确答案来源片段ID → 形成测试集
```

**实现思路**：
1. 从知识库中挑选 20-30 篇代表性文档
2. 阅读文档内容，针对关键信息点编写问题
3. 记录问题对应的"标准答案"（直接从文档摘录）
4. 标注答案来源的片段 ID（用于检索评测）

**测试数据格式**：
```json
{
  "id": "test_001",
  "question": "系统如何处理向量化失败的文档？",
  "answer": "系统采用补偿机制，将失败文档状态标记为1，通过定时任务重试，最多重试5次后标记为状态3",
  "relevant_chunk_ids": ["file_abc_chunk_12", "file_abc_chunk_13"],
  "source_file": "系统设计文档.pdf",
  "difficulty": "medium"
}
```

**优点**：
- 答案准确可控，无幻觉风险
- 可以评测"检索准确性"
- 数据质量高

**缺点**：
- 人工成本高
- 规模有限（通常 50-100 条）

**适用场景**：论文实验、核心功能验证

---

### 方案 C：纯检索层评测（推荐）

**核心思路**：不评测最终生成答案，**只评测检索阶段的召回质量**

**流程**：
```
编写问题 → 标注相关片段ID → 调用检索接口 → 对比召回结果 → 计算指标
```

**测试数据格式**：
```json
{
  "id": "test_001",
  "question": "Kafka消费者如何处理文件解析失败？",
  "relevant_chunk_ids": ["file123_chunk_5", "file123_chunk_6"]
}
```

**评测指标计算**：
```
Recall@K = |召回结果 ∩ 标注片段| / |标注片段|
Precision@K = |召回结果 ∩ 标注片段| / K
MRR = 1 / (第一个相关片段的排名位置)
```

**示例**：
- 标注相关片段：[chunk_5, chunk_6]
- 系统召回 Top-10：[chunk_3, chunk_5, chunk_8, chunk_6, ...]
- Recall@10 = 2/2 = 1.0（两个都召回了）
- Precision@10 = 2/10 = 0.2
- MRR = 1/2 = 0.5（chunk_5 排在第2位）

**优点**：
- 不依赖 LLM 生成质量，结果客观可复现
- 评测速度快，可批量运行
- 最符合论文中描述的评测方式
- 可以对比不同检索策略（纯KNN vs 混合检索）

**缺点**：
- 不评测最终答案质量
- 仍需人工标注相关片段

**适用场景**：检索策略对比实验、日常回归测试

---

## 推荐方案：方案 C + 小规模人工标注

### 实施步骤

#### 第一阶段：构建测试数据（1-2天）

1. **导出文档片段样本**
   - 从 ES 导出 20-30 个文档的片段
   - 覆盖不同类型：API文档、设计文档、操作手册等

2. **人工编写测试问题**
   - 每个文档场景编写 3-5 个问题
   - 问题类型：事实型、流程型、对比型
   - 目标：100 个测试问题

3. **标注相关片段**
   - 为每个问题标注 1-3 个相关片段 ID
   - 记录标注者和标注时间

#### 第二阶段：实现评测代码

1. **评测服务**
   ```java
   // EvaluationService.java
   - loadTestDataset()      // 加载测试集
   - runEvaluation()        // 执行评测
   - calculateMetrics()     // 计算指标
   - generateReport()       // 生成报告
   ```

2. **评测接口**
   ```
   POST /api/admin/evaluation/run
   GET  /api/admin/evaluation/report
   ```

3. **评测报告格式**
   ```json
   {
     "timestamp": "2024-01-15T10:30:00",
     "testset_size": 100,
     "metrics": {
       "recall_at_10": 0.79,
       "precision_at_10": 0.61,
       "mrr": 0.72
     },
     "comparison": {
       "bm25_only": { "recall_at_10": 0.58 },
       "knn_only": { "recall_at_10": 0.71 },
       "hybrid": { "recall_at_10": 0.79 }
     }
   }
   ```

#### 第三阶段：补充其他评测

1. **性能评测**
   - 添加请求耗时埋点
   - 统计 P50/P90/P99 延迟

2. **用户反馈**
   - 前端添加点赞/点踩按钮
   - 后端记录反馈日志

---

## 数据库表设计（可选）

```sql
-- 测试数据集
CREATE TABLE evaluation_testset (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    question TEXT NOT NULL,
    relevant_chunk_ids JSON NOT NULL,  -- ["chunk_1", "chunk_2"]
    source_file VARCHAR(255),
    difficulty ENUM('easy', 'medium', 'hard'),
    created_by VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 评测运行记录
CREATE TABLE evaluation_runs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    testset_size INT,
    recall_at_10 DECIMAL(5,4),
    precision_at_10 DECIMAL(5,4),
    mrr DECIMAL(5,4),
    config JSON,  -- 检索配置参数
    details JSON  -- 每条测试的详细结果
);
```

---

## 时间估算

| 任务 | 预计耗时 |
|-----|---------|
| 构建 100 条测试数据 | 1-2 天 |
| 实现评测服务代码 | 0.5 天 |
| 运行评测 + 生成报告 | 0.5 天 |
| 添加性能埋点 | 0.5 天 |
| 添加用户反馈功能 | 0.5 天 |
| **总计** | **3-4 天** |

---

## 备注

- 测试数据应定期更新，保持与知识库同步
- 可考虑将评测集成到 CI/CD 流程，每次发布前自动运行
- 后续可扩展：A/B 测试、在线评测、用户满意度追踪

---

## 精简实施方案（本科毕设适用）

### 数据规模建议

| 项目 | 建议值 | 说明 |
|------|--------|------|
| 文档数量 | 10-20 篇 | 技术文档、设计文档、README 等 |
| 总字数 | 10-30 万字 | 不需要论文中声称的 2000 万字 |
| Chunk 数量 | 2000-5000 个 | 足够让检索有区分度 |
| 测试问题数 | 50-80 条 | 自己标注，每条标注 1-2 个相关片段 |

### 现有代码基础

`HybridSearchService.java` 中已有的检索方法：

| 策略 | 方法 | 状态 |
|------|------|------|
| 混合检索（KNN + BM25 rescore） | `searchWithPermission()` | ✅ 已实现 |
| 纯 BM25 | `textOnlySearchWithPermission()` | ✅ 已实现 |
| 纯 KNN | 无 | ❌ 需新增 |

### 待实现功能清单

#### 1. 新增纯 KNN 检索方法
- 复制 `searchWithPermission()` 方法
- 去掉 `rescore` 部分（BM25 重排序）
- 方法名：`knnOnlySearchWithPermission()`

#### 2. 评测服务 `EvaluationService`
```java
// 核心方法
- loadTestDataset()      // 从 JSON/CSV 加载测试集
- runEvaluation()        // 执行评测（支持指定检索策略）
- calculateMetrics()     // 计算 Recall@K, Precision@K, MRR
- generateReport()       // 生成评测报告
```

#### 3. Chunk 导出接口（方便标注）
```sql
-- 导出所有 chunk 用于标注
SELECT
    CONCAT(file_md5, '_', chunk_id) as chunk_unique_id,
    file_md5,
    chunk_id,
    LEFT(text_content, 200) as content_preview
FROM document_vectors
ORDER BY file_md5, chunk_id;
```

### 测试集数据格式

```json
{
  "id": "test_001",
  "question": "系统如何处理向量化失败？",
  "relevant_chunk_ids": ["abc123_3", "abc123_4"]
}
```

### 标注流程

1. 上传文档到系统，等待切片完成
2. 导出 chunk 列表（chunk_id + 内容预览）
3. 针对文档内容编写 50-80 个问题
4. 每个问题找到对应的 chunk_id 记录下来
5. 整理成 JSON 测试集文件

### 评测输出示例

```json
{
  "timestamp": "2024-01-15T10:30:00",
  "testset_size": 50,
  "results": {
    "bm25_only": {
      "recall_at_10": 0.58,
      "precision_at_10": 0.42,
      "mrr": 0.51
    },
    "knn_only": {
      "recall_at_10": 0.71,
      "precision_at_10": 0.53,
      "mrr": 0.64
    },
    "hybrid": {
      "recall_at_10": 0.79,
      "precision_at_10": 0.61,
      "mrr": 0.72
    }
  }
}
```

---

## 论文选择与修改建议

### 两篇论文对比

| 维度 | GPT 论文 | Claude 论文 |
|------|---------|------------|
| 章节数 | 6 章 | 7 章 |
| 理论深度 | 适中，够用 | 更深（幻觉机制、注意力、前沿RAG） |
| 评估章节 | 第六章（实验与评估） | 第六章（实验与评估） |
| 数据声称 | 500篇/2000万字/45000片段/200问题 | 同左 |

### 建议：采用 GPT 论文

理由：
1. **结构更紧凑**：6 章 vs 7 章，本科毕设不需要太长
2. **理论适中**：Claude 论文的幻觉机制、语义熵等内容太深，答辩时老师追问可能答不上来
3. **改动更少**：GPT 论文的第六章结构和简化方案更匹配

### 论文需修改的内容（仅第六章）

| 原文内容 | 修改为 |
|---------|--------|
| 500 篇技术文档 | 15-20 篇 |
| 2000 万字 | 10-30 万字 |
| 45000 个文本片段 | 2000-5000 个 |
| 200 个测试问题 | 50-80 个 |
| Recall@10 = 0.79 | 实际跑出来的数值 |
| Precision@10 = 0.61 | 实际跑出来的数值 |
| MRR = 0.72 | 实际跑出来的数值 |

**其他章节（架构设计、知识库构建、系统实现）不需要修改。**

### 可选：从 Claude 论文补充的内容

如果觉得理论部分太薄，可从 Claude 论文挑选 1-2 个点补充到第二章：
- Self-RAG 简介（自适应检索）
- CRAG 简介（检索质量评估与纠错）

**注意**：不要全搬 Claude 论文的理论部分，避免答辩时被追问细节