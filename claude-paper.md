# 摘要

近年来，大语言模型（Large Language Model, LLM）在通用对话、代码生成和知识问答等任务上表现出色，但其内部知识难以更新且存在"幻觉"（hallucination）问题，难以直接满足企业内部知识问答等对可追溯性与可靠性要求较高的场景。检索增强生成（Retrieval-Augmented Generation, RAG）通过在生成前检索外部知识库，将模型输出与真实文档对齐，被认为是一条兼顾准确性与成本的工程化路径【4–6】。 本文面向企业/团队内部的技术文档与项目文档场景，设计并实现了一个基于 RAG 的多租户对话式知识问答系统。系统支持文档上传与异步解析、文本清洗与语义切分、向量化与 Elasticsearch 向量索引构建，以及基于混合检索（向量 KNN + BM25）的对话式问答能力。为降低幻觉风险，系统在答案中显式展示命中文档片段，并通过日志记录检索结果与回答内容，为后续基于现有 RAG 评测体系的量化评估提供数据基础【7】。

**本文的主要工作与创新点包括：**

1. **面向企业场景的 RAG 架构落地**：在典型 RAG 流程的基础上，引入多租户权限控制与组织标签，实现用户、文档和检索结果之间的细粒度访问控制。
2. **"文件 → 片段 → 向量 → 索引"的异步构建流程**：通过 Kafka 事件驱动与 MySQL 中间表设计，实现文档解析、向量化与 Elasticsearch 批量写入的解耦和失败补偿，提高系统可靠性。
3. **结合长上下文问题的检索与切分策略**：参考 Lost in the Middle、LooGLE 等工作关于长上下文利用不足的结论【8–10】，设计了基于段落与标题结构的分段策略，兼顾检索粒度与语义完整性。
4. **可评估、可扩展的日志与指标体系**：在系统中埋点记录查询、召回文档、模型回答和用户反馈，映射到 RAG 评测综述中提出的相关性、忠实度等指标【7】【24】，为后续自动化评估与改进提供基础。

实验与试用结果表明，该系统能够在企业内部技术文档场景下提供较为稳定的问答效果，相比直接将长文档拼接到上下文的方式，在响应延迟可控的前提下显著提升了答案的可追溯性与可维护性。

**关键词**：大语言模型；检索增强生成；向量检索；Elasticsearch；知识库问答

------

# Abstract

Large Language Models (LLMs) have achieved impressive performance on open-domain dialogue, code generation, and knowledge-intensive tasks. However, they suffer from hallucinations and outdated parametric knowledge, which makes them unsuitable for high-stakes enterprise scenarios requiring reliability and traceability. Retrieval-Augmented Generation (RAG) mitigates these issues by retrieving external knowledge from dedicated corpora and conditioning the generation on the retrieved passages【4–6】.

This thesis presents the design and implementation of a multi-tenant RAG-based conversational knowledge assistant for internal technical documentation. The system supports document upload, asynchronous parsing, text cleaning and semantic segmentation, dense embedding generation, vector indexing in Elasticsearch, and hybrid retrieval (vector KNN + BM25) for conversational question answering. To reduce hallucinations, the system surfaces cited passages alongside generated answers and logs retrieval results and responses for later evaluation according to existing RAG evaluation frameworks【7】.

Our contributions are fourfold: (1) we adapt the generic RAG architecture to multi-tenant enterprise environments with fine-grained access control; (2) we design a robust asynchronous document-to-vector pipeline based on Kafka and an intermediate relational schema; (3) we propose a segmentation strategy informed by recent findings on long-context LLMs【8–10】; and (4) we implement a logging and metric system aligned with recent surveys on hallucination and RAG evaluation【2,3,7】.

**Keywords**: Large Language Models; Retrieval-Augmented Generation; Vector Search; Elasticsearch; Knowledge Base QA

------

## 第一章 绪论

### 1.1 研究背景与意义

生成式大模型在教育、软件工程和日常学习中已经快速普及。研究表明，学生在学习中对生成式 AI 的信任程度显著影响其实际使用行为与学习效果【1】；在程序员群体中，GitHub Copilot 等代码生成助手已经显著改变了日常开发工作流【17,18】。 然而，通用 LLM 仍然面临两类核心问题：

1. **知识不可控与不可追溯**：模型内部参数存储的世界知识无法增量更新，也很难追踪某一回答具体来源于何处。
2. **幻觉与长上下文利用不足**：大量研究系统地梳理了 LLM 幻觉的分类、成因和缓解方法，指出在开放领域与知识密集型任务中，幻觉是影响可靠性的核心挑战之一【2,3】。尽管主流模型的上下文窗口不断增大，Lost in the Middle 和 LooGLE 等工作指出，模型在长上下文条件下容易忽略中部信息，对真正长依赖的捕获能力仍然有限【8–10】。

与此同时，在知识更新方面，单纯依赖参数微调难以及时扩充模型的外部知识，导致模型在时效性和领域专用知识上存在不足。针对上述问题，检索增强生成（RAG）被视为在工程实践中平衡正确性、可维护性与成本的一条重要路径：RAG 将"知识"从模型参数中分离出来，存入可更新、可控的外部知识库，再通过检索模块在推理时引入相关文档【4–6】。 在企业/团队内部场景中（例如技术方案文档、接口文档、产品说明书等），传统的搜索方式往往无法理解自然语言问题或跨文档的复杂依赖，而直接使用长上下文 LLM 又会带来高成本与幻觉风险。构建一个基于 RAG 的内部知识问答系统，能够：

- 让知识库随文档变更自动更新，降低维护成本；
- 通过检索结果展示与引用，增强答案的可追溯性与用户信任；
- 结合权限模型，保障不同组织、项目之间的数据隔离与安全。

因此，研究并实现一个面向内部技术文档的 RAG 对话系统，具有重要的工程与应用价值。

### 1.2 国内外研究现状

#### 1.2.1 大语言模型与对话系统研究现状

Transformer 结构的提出标志着预训练语言模型时代的开启，为后续的 GPT 系列、T5 等模型奠定了基础【19】。基于预训练-微调范式的大模型在通用对话、问答和代码生成等任务上取得了显著进展，并逐步被集成到 IDE、浏览器、Office 套件等开发与办公工具之中【16–18】。 在长上下文能力方面，研究逐渐从"扩大可接受序列长度"转向"评估是否真正利用了上下文"。Lost in the Middle 通过多文档问答与键值检索任务发现，当关键信息位于长上下文中部时，模型性能显著下降【8】；LooGLE 则构造了包含 2 万至 10 万 token 文档的基准，系统评估不同模型在短依赖、长依赖等情形下的表现，指出当前模型在"真·长依赖"任务上仍然表现不佳【9】。更近期的长上下文综述则从模型结构、训练策略与评测维度系统梳理了长上下文 LLM 的研究版图【10】。 在具体应用层面，Nam 等人提出的 IDE 内嵌对话式助手针对代码理解任务进行了实证研究，证明了"在开发环境中与 LLM 对话"的交互方式有助于开发者更高效地理解复杂代码【16】；与之类似，Grounded Copilot 对程序员使用 Copilot 的行为模式进行了扎根理论分析，揭示了"加速模式"与"探索模式"等典型交互形态【17】；Exempla Gratis 则通过自动挖掘代码库，为 API 使用提供高质量示例，展示了"文档 + 代码示例"对开发效率的提升【18】。 这些工作从不同角度说明：对话式界面 + 高质量知识源是提升开发与学习效率的重要方向，也为本文系统的交互方式提供了参考。

#### 1.2.2 检索增强生成（RAG）相关研究现状

Lewis 等人最早系统提出了 RAG 框架，将检索器与生成器通过端到端方式结合，用密集向量检索到的文档作为条件输入生成答案，在开放域问答等任务中取得了显著效果【4】。在此之前，Chen 等提出的 DrQA 系统通过"检索 + 阅读"的两阶段框架开创了开放领域问答的新范式【27】；Karpukhin 等的 DPR 模型引入双塔编码的密集向量检索，有效缓解了纯关键词检索的词汇匹配局限【28】；REALM 框架则将检索融入预训练过程，实现模型在推理时自主检索知识并生成答案【29】；DeepMind 的 RETRO 模型在约 2 万亿 token 规模的语料上验证了检索对于超大规模语言模型的重要作用【30】；此外，检索增强也被引入对话系统，Facebook 的相关工作通过访问互联网检索结果，显著提升了聊天机器人的事实一致性与时效性【31】。 随后的综述工作从不同角度对 RAG 进行了系统梳理。Gao 等人从"大模型 + 外部知识库"的视角，将 RAG 划分为 Naive RAG、Advanced RAG 与 Modular RAG 等不同范式，详细分析了检索、生成和增强三个子模块的设计空间【5】；Huang & Huang 则聚焦于文本生成任务，梳理了检索增强文本生成的典型系统结构、应用场景与挑战【6】。 在此基础上，近年来出现了大量有代表性的改进方法。例如，Self-RAG 在生成过程中引入"自反思"与"可控检索"机制，让模型自行判断是否需要检索，以及如何评价检索结果的质量【11】；LongRAG 则充分利用长上下文 LLM 的能力，通过将文档聚合为更长的检索单元，缓解传统 RAG 中"重检索器、轻阅读器"的设计不平衡问题【12,13】。RAG-Fusion 提出生成多个查询并采用互惠排名融合，提高了检索到关键信息的覆盖率【21】。另外，REPLUG 等框架表明即使将检索结果简单前置接入现有闭源 LLM，同样可以显著提升其在知识问答上的准确性【26】。总体来看，这些研究为本文提供了三个重要启示：

1. RAG 是缓解幻觉、支持知识更新的有效手段；
2. 检索模块与生成模块需要协同设计，简单的固定 top-k 拼接存在局限；
3. 长上下文 LLM 的出现，为"长检索单元 + 长阅读器"的新型 RAG 架构提供了可能。

#### 1.2.3 向量检索与知识库构建研究现状

在向量检索方面，HNSW 图结构通过构建多层可导航小世界图，实现了高召回率与对高维向量的高效近似最近邻搜索【14】；Faiss 则提供了一整套向量索引与压缩算法，已经成为许多向量数据库和检索系统的基础组件【15】。工业界常用的 Elasticsearch 在传统倒排索引的基础上引入了 dense_vector 与 kNN 查询能力，支持基于 HNSW 的近似最近邻检索，并可结合 BM25、过滤器与权限控制等机制构建混合检索与复杂查询流水线。相较于专用向量数据库，在许多已有 ES 集群的场景中，直接利用其向量检索能力可以降低部署和运维成本。

### 1.3 本文主要研究内容与创新点

围绕企业内部技术文档问答这一目标，本文主要研究内容包括：

1. **基于 RAG 的对话系统总体架构设计**：设计前端展示层、后端服务层、模型服务与 RAG 推理层以及数据存储与日志模块，明确各模块之间的调用关系与边界。
2. **知识库构建与索引设计**：对多源异构文档进行解析与清洗，设计基于标题与段落结构的切分策略，构建包含文本、向量及权限元数据的 Elasticsearch 索引。
3. **对话流程与检索策略设计**：设计从用户输入到模型回答的端到端流程，包括查询向量化、KNN 召回、BM25 重排序、权限过滤与 Prompt 构造等环节。
4. **系统实现与评估准备**：基于 Spring Boot、Kafka、Elasticsearch 与前端框架，完成系统核心功能实现，并设计日志与指标体系，为后续基于现有 RAG 评测综述的系统评估提供数据支撑【7】。

本文的创新点主要体现在：

- 将 RAG 架构与多租户权限模型结合，支持组织维度的文档隔离与授权；
- 设计了"数据库中间表 + Kafka 事件驱动"的异步向量化管线，提升了失败恢复与运维可观测性；
- 基于长上下文研究结论优化文本分段策略，在检索粒度与语义完整性之间做权衡；
- 通过统一日志结构，将系统运行数据映射到 RAG 评测中的 Retrieval/Generation 指标，为证据驱动的系统迭代奠定基础。

### 1.4 论文结构安排

全文结构安排如下：

- 第一章：介绍研究背景与意义，梳理相关研究现状，给出本文的研究内容与创新点。
- 第二章：介绍预训练大模型、文本嵌入、向量检索与 RAG 框架的理论基础，并深入分析大模型幻觉问题与注意力机制的局限性。
- 第三章：给出基于 RAG 的对话系统总体需求分析与架构设计。
- 第四章：详细阐述知识库构建流程与向量索引设计。
- 第五章：介绍系统的关键实现，包括后台服务、前端交互与日志与错误处理机制。
- 第六章：通过检索质量、系统性能、可靠性与用户体验四个维度进行系统评估。
- 第七章：总结全文工作，分析系统局限并展望后续研究方向。

## 第二章 相关理论基础

### 2.1 预训练大语言模型与 Transformer 基础

Transformer 采用多头自注意力机制与位置编码，摆脱了 RNN 对序列顺序的强依赖，支持大规模并行训练【19】。在此基础上，GPT、T5 等预训练模型通过在大规模语料上学习通用语言模式，再在下游任务上进行微调，逐渐演变为当前的指令微调大模型与对话式助手。

在工程实践中，本文系统将大模型视作一个**黑盒生成器**：通过 HTTP/WS 接口接收 Prompt，返回流式或一次性文本输出。系统设计的重点不在于模型内部结构，而在于如何为其构造高质量、可追溯的上下文。

### 2.2 文本表示与嵌入技术

词向量与句向量是将离散文本映射到连续高维空间的核心手段。早期的 Word2Vec、GloVe 等方法通过上下文共现学习静态词向量，而基于 Transformer 的文本嵌入模型可以为子词、句子甚至文档生成上下文相关的向量表示。

在 RAG 系统中，嵌入模型承担着**检索空间构造**的任务：语义相似的问句与文档片段，应当在向量空间中距离较近。原始 RAG 论文中使用 Dense Passage Retrieval (DPR) 作为检索器，BART 作为生成器【4】，体现了"dense embedding + 生成模型"的典型组合。

本文采用的嵌入服务通过 HTTP 接口提供批量向量化能力，对分段后的文档块进行向量化，并将向量与原始文本、元数据一并写入 Elasticsearch。

### 2.3 向量检索与 Elasticsearch 基础

向量检索的目标是在高维空间中高效找到与查询向量最相近的一组向量。由于精确最近邻搜索在高维空间中复杂度较高，工业界普遍采用近似最近邻（Approximate Nearest Neighbor, ANN）算法。HNSW 通过构建多层小世界图，支持在高召回率的前提下实现对百万级向量集合的亚线性检索【14】；Faiss 则将多种向量索引结构（包括 HNSW、PQ 等）在统一框架下实现，为向量数据库与检索系统提供基础能力【15】。

Elasticsearch 在传统倒排索引基础上引入 dense_vector 类型与 kNN 查询，内部使用 HNSW 作为默认向量索引结构，支持配置向量维度、距离度量、图的 M 与 ef 参数等。本文采用的混合检索策略为：

1. 使用 dense_vector + HNSW 进行 KNN 初筛，召回 topK × N 条候选；
2. 基于 BM25 对候选进行重排序，将关键词与语义相似度综合考虑；
3. 应用多租户权限过滤，保证用户只看到其有权限访问的文档。

### 2.4 检索增强生成（RAG）框架

RAG 的基本流程包括：

1. **检索阶段**：将用户问题编码为向量，在向量索引中检索若干相关文档片段；
2. **增强阶段**：将问题与检索到的文档拼接为 Prompt 或结构化上下文；
3. **生成阶段**：调用大模型生成答案，并可附带引用与解释。

综述工作表明，RAG 在开放域问答、领域问答等任务上显著提升了答案的正确性与可解释性，但也存在检索召回质量不稳定、固定 top-k 拼接导致信息冗余与冲突等问题【5–7】。改进方法包括：在检索前预判是否需要检索，控制检索频率与规模（Self-RAG）【11】；结合长上下文 LLM，将多个文档聚合为更长的检索单元（LongRAG）【12,13】。

本文系统采用相对工程化、可落地的 RAG 流程：固定 top-k + 混合检索 + 简单重排序，同时通过日志与指标为后续引入更复杂的动态检索策略预留空间。

### 2.5 大模型幻觉问题深入分析

#### 2.5.1 幻觉的定义与分类体系

大型语言模型的幻觉问题已成为制约其可信应用的核心挑战。幻觉是指模型生成的内容在语义上看似合理，却与事实不符或与输入矛盾。根据2023-2025年最新研究，LLM幻觉可从多个维度进行分类【2,3,37】。

**按事实准确性分类**，幻觉主要分为事实性幻觉（Factuality Hallucination）和忠实度幻觉（Faithfulness Hallucination）。事实性幻觉指模型生成与现实世界事实相矛盾的内容，包括**实体错误**（如将电话发明者错误归为爱迪生）和**关系错误**（错误描述实体间关联）。忠实度幻觉则指生成内容与用户提供的指令或上下文信息不一致，常见于摘要、翻译等任务中。

**按信息来源分类**，可区分为内在幻觉（Intrinsic）与外在幻觉（Extrinsic）。内在幻觉表现为输出直接与提供的源上下文相矛盾，而外在幻觉则是输出无法通过源上下文或外部知识库验证——内容看似合理却缺乏支持。Zhang等人在其综述中进一步提出三分类框架：**输入冲突幻觉**（与用户输入矛盾）、**上下文冲突幻觉**（与对话历史矛盾）、以及**事实冲突幻觉**（与世界知识矛盾）【3】。

#### 2.5.2 幻觉的成因机制

幻觉的成因涉及模型训练和推理的多个阶段【2,37】。**训练数据层面**，预训练语料库不可避免地包含过时、错误或不完整的信息。模型的知识存在明确的时间边界（知识截止），且对长尾分布中的低频知识记忆不可靠。研究表明，主流LLM在处理年查询量低于100万的实体时，错误率显著上升【25】。

**解码策略的影响**同样不可忽视。采样温度过高会增加随机性导致更多幻觉，而过低则可能造成重复输出。对比解码（Contrastive Decoding）等方法可有效改善推理准确性。Top-k/Top-p采样通过限制候选token数量可减少离谱输出，但参数设置需要精细权衡。

**模型架构本身也存在固有限制**。Transformer的位置编码在长文本中逐渐失效，导致"中间遗忘"现象；注意力机制无法完美捕捉所有长距离依赖关系；更关键的是，模型难以准确判断自身知识的边界——这种**元认知缺失**是幻觉问题的深层根源。

**对齐阶段引入的问题**近年来受到越来越多关注。RLHF训练可能导致模型产生**奉承倾向（Sycophancy）**——即使用户提供误导性前提也会附和【44】。此外，监督微调（SFT）阶段可能使模型拟合超出其预训练知识边界的内容，进一步加剧幻觉风险。

#### 2.5.3 幻觉检测与缓解的前沿方法

**SelfCheckGPT**是零资源黑盒检测方法【38】。其核心思想基于一个简单但有效的假设：如果LLM真正掌握某概念，多次采样的响应应该语义一致；而幻觉内容则会出现显著分歧。该方法通过BERTScore、自然语言推理（NLI）、n-gram重叠等多种方式计算多次采样间的一致性，无需外部数据库即可检测幻觉。

**FActScore**采用原子事实分解的思路【39】：将长文本拆解为独立的原子事实单元，然后计算被可靠知识源（如Wikipedia）支持的比例。研究揭示了一个惊人发现——ChatGPT在人物传记任务上仅达58%的FActScore，意味着近一半的原子事实无法被验证。

**语义熵（Semantic Entropy）**方法发表于Nature【40】，代表了幻觉检测的重要突破。传统方法在词序列层面计算不确定性，但"同一意思可以用多种方式表达"这一语言特性导致了系统性误判。语义熵通过在语义空间而非词汇空间计算熵值，有效解决了这一问题，能够检测GPT-4等模型在长文本生成中的幻觉。

在**缓解策略**方面，**Fact-RLHF**在奖励模型中增强事实信息权重，缓解奖励黑客现象【55】。直接偏好优化（DPO）则将RLHF简化为偏好对的直接优化，训练过程更加稳定高效。

#### 2.5.4 RAG与幻觉的双向关系

RAG通过实时检索外部可信来源，将模型响应锚定于事实数据，是当前最有效的幻觉缓解手段之一。研究表明，结合RAG、RLHF和护栏系统可显著减少幻觉【5,6】。然而，RAG本身也可能引入新问题：**检索噪声**（不相关或低质量的检索结果误导生成）、**知识冲突**（检索内容与模型参数知识矛盾时的处理困难）、以及**上下文长度诅咒**（长上下文中模型可能忽视中间位置的关键信息）【8】。

针对RAG幻觉，**ReDeEP**方法通过解耦外部上下文和参数知识利用来检测RAG特有幻觉【57】；**LRP4RAG**则基于层级相关性传播机制分析注意力分布，识别生成内容是否忠实于检索文档【56】。

### 2.6 Transformer注意力机制与长上下文问题

#### 2.6.1 自注意力机制的原理与计算瓶颈

Transformer的自注意力机制是其处理序列数据的核心【19】。给定输入序列，通过线性变换生成查询（Q）、键（K）、值（V）三个矩阵，注意力权重通过Q与K的点积计算并经softmax归一化后与V相乘得到输出。这一机制使模型能够动态关注序列中任意位置的信息，但代价是**O(n²)的计算复杂度和内存需求**。

这意味着当序列长度翻倍时，计算量增加4倍。对于100K token的序列，需要存储约**100亿个**注意力权重值。这种二次复杂度是Transformer处理长序列的根本瓶颈，早期模型（如BERT）的上下文窗口因此限制在512-2048 token。

#### 2.6.2 长上下文场景的核心挑战

**注意力稀释（Attention Dilution）**是长上下文处理的核心挑战。由于softmax函数的归一化特性，当序列长度n增大时，每个token分配到的平均注意力权重约为1/n。这导致重要信息被淹没、噪声干扰增加，在百万token的上下文中，单个关键句子变得"统计上不显著"。研究表明，当上下文超过最大窗口的30-50%时，幻觉风险显著增加【10】。

**位置偏差（Position Bias）\**表现为模型对不同位置信息的差异化处理。LLM普遍存在\**首位偏差**（倾向于记住序列开头）和**近因偏差**（对最近信息更敏感），而序列中间的信息更容易被忽略。

#### 2.6.3 "Lost in the Middle"现象深度解析

Liu等人在TACL发表的经典论文系统研究了这一现象【8】。其**核心发现**是：当关键信息位于输入上下文的开头或结尾时，模型性能最佳；当信息位于中间位置时，性能显著下降——即使是专门训练的长上下文模型（如GPT-3.5-Turbo 16K、Claude-1.3 100K）也存在此问题。

这一现象的形成原因涉及多个层面：注意力机制在长距离依赖建模上的固有缺陷、位置编码随距离增加逐渐失效、以及训练数据中重要信息多集中在首尾位置形成的分布偏差。

#### 2.6.4 长上下文优化的技术路径

**稀疏注意力**是降低复杂度的主流方案。**Longformer**结合滑动窗口注意力（局部）与全局注意力（特定token如[CLS]），将复杂度从O(n²)降至O(n)，支持处理4,096+ token的文档【46】。**BigBird**通过随机注意力、局部窗口和全局token三种模式的组合，从理论上证明了稀疏注意力是全注意力的通用近似器，可处理8倍于标准Transformer的序列长度。

**位置编码改进**是另一重要方向。**RoPE（旋转位置编码）**使用旋转矩阵编码相对位置，无需额外参数且天然支持长度外推，已成为LLaMA、Mistral、Gemma等主流模型的默认选择。**ALiBi**在注意力分数上添加与距离成比例的线性偏置，训练速度优于RoPE但长距离信息捕获能力较弱。**YaRN**基于RoPE实现高效上下文窗口扩展，仅需不到0.1%预训练数据的微调即可将LLaMA模型扩展至64K-128K上下文【48】。

**状态空间模型（SSM）\**代表了架构层面的根本性创新。\*\*Mamba\*\*引入选择性状态空间模型，实现内容感知的信息传播，达到\**线性时间复杂度**【45】。其推理速度比Transformer快5倍，首次在语言建模任务上与同规模Transformer匹敌。核心创新在于让SSM参数成为输入的函数，解决了传统SSM无法进行基于内容推理的问题。

**记忆机制**提供了另一种思路。**Memorizing Transformers**使用外部记忆存储历史(key, value)对，通过kNN近似检索访问长达262K token的上下文，无需重新训练即可在推理时获取新知识【50】。

#### 2.6.5 RAG作为长上下文问题的解决方案

RAG通过外部检索绕过上下文长度限制，具有三大优势：**精准检索**只将最相关的文档片段放入上下文，**减少噪声**避免注意力稀释问题，**无限扩展**理论上可访问任意规模的知识库。

Li等人在EMNLP发表的论文给出了RAG与长上下文LLM的系统对比【54】：资源充足时，长上下文LLM在平均性能上优于RAG；但RAG的成本优势（可低至长上下文方案的0.1%）使其在实际应用中仍不可替代。研究还发现，大多数模型性能在特定上下文大小后开始下降（如Llama-3.1-405b在32k token后）。

最佳实践建议采用**混合策略**：简单查询、少量文档优先使用长上下文；大规模数据集、实时更新需求优先使用RAG；复杂推理任务则采用混合架构。**Self-Route**方法基于模型自我反思动态路由查询到RAG或长上下文，在降低计算成本的同时保持性能。

### 2.7 RAG技术的前沿发展与瓶颈

#### 2.7.1 RAG的演进路径

RAG技术的发展可划分为四个阶段【5,58】。**Naive RAG**采用简单的"检索-阅读"工作流程，依赖TF-IDF和BM25等基于关键词的稀疏检索技术。虽然易于实现且对事实查询有效，但缺乏语义感知能力，输出碎片化。

**Advanced RAG**引入密集检索（如DPR【28】）、神经重排序和多跳检索技术。关键优化包括查询重写（优化用户查询以提高检索精度）、混合检索（结合稀疏和密集检索的优势）、以及使用交叉编码器对初始检索结果进行精细排序。

**Modular RAG**采用组件化、可插拔架构设计，将RAG系统分解为查询分析器、检索器、重排器、生成器等独立模块。这种设计提高了系统灵活性，允许针对特定任务优化各组件。

**Agentic RAG**是2024年最重要的发展方向【58】，通过嵌入自主AI智能体到RAG管道中，引入四种核心设计模式：**反思**（自我评估和纠错）、**规划**（分解复杂任务）、**工具使用**（动态调用外部工具）、**多智能体协作**（专业化分工）。

#### 2.7.2 前沿RAG优化技术

**Self-RAG**训练单一语言模型按需自适应检索段落，通过特殊的"反思令牌"生成和评估检索内容及自身输出【11】。反思令牌分为**检索令牌**（指示检索需求）和**批评令牌**（评估生成质量）两类。实验显示Self-RAG（7B/13B参数）在开放域QA、推理和事实验证任务上显著优于ChatGPT和检索增强的Llama2-chat，并在ICLR 2024获得Oral presentation（top 1%）。

**Corrective RAG (CRAG)**设计轻量级检索评估器评估检索文档的整体质量，返回置信度分数以触发三种不同行动【51】：**Correct**（至少一个文档相关，继续生成）、**Incorrect**（所有文档不相关，启动网络搜索补充）、**Ambiguous**（不确定，需要进一步验证）。CRAG还采用"分解-重组"算法，选择性关注关键信息并过滤无关内容。

**Adaptive-RAG**使用T5-Large分类器预测查询复杂度，动态选择最适合的策略【52】：简单查询无需检索直接LLM推理，中等复杂度采用单跳检索增强，复杂多步查询采用迭代多跳检索。在FLAN-T5模型上，复杂查询的处理时间减少高达27.18秒。

**GraphRAG**由微软研究院提出【53】，使用LLM从文本中自动提取知识图谱，通过社区摘要实现层级化知识组织。分为两阶段：(1) 从源文档导出实体知识图谱；(2) 预生成社区摘要用于查询时增强。GraphRAG在全局性问题（如"数据集的主要主题是什么？"）上显著优于基线RAG，在全面性和多样性指标上达到70-80%的胜率。

**HyDE（假设性文档嵌入）**首先使用LLM生成"假设性文档"作为查询的理想答案，然后将该假设文档编码为嵌入向量进行相似度搜索【47】。这种"文档对文档"的匹配方式有效弥合了查询与文档分布之间的语义鸿沟，特别适用于零样本跨领域检索场景。

#### 2.7.3 RAG的主要瓶颈

**检索质量问题**是RAG系统的首要挑战。语义鸿沟导致查询与文档之间的不匹配；BM25在精确匹配上有优势但缺乏语义理解，密集检索虽然语义能力强但对长尾查询表现较弱；此外，"大海捞针"问题使得关键信息位于上下文中间时性能显著下降【8】。

**知识冲突**是另一复杂问题。外部检索知识可能与LLM的参数化知识矛盾，检索到过时或错误信息时的处理机制尚不完善。研究表明，当检索内容与模型先验知识冲突时，模型行为不可预测【25】。

**延迟和成本**制约着RAG的规模化应用。多次检索-生成循环增加响应延迟，大规模API调用的计算成本高昂。GraphRAG等高级方法的索引成本尤为显著——构建知识图谱需要大量LLM调用。

**评估困难**阻碍了技术迭代。RAG系统缺乏标准化评估框架，主要评估维度包括上下文相关性、答案忠实度、答案相关性。RAGAS和ARES是目前主流评估框架【59,60】，但在复杂数据集上仍存在局限。

### 2.8 本章小结

本章从预训练大模型、文本嵌入、向量检索与RAG框架等方面系统介绍了本文系统所依赖的理论基础。特别地，本章深入分析了大模型幻觉问题的分类体系、成因机制和前沿检测缓解方法，阐述了Transformer注意力机制的计算瓶颈、Lost in the Middle现象和长上下文优化技术路径，并梳理了RAG从Naive到Agentic的演进历程以及Self-RAG、CRAG、GraphRAG等前沿优化技术。这些理论分析为后续章节的系统设计与实现提供了重要指导，也说明了在企业场景中采用RAG架构的必要性和合理性。

## 第三章 基于 RAG 的对话系统总体设计

### 3.1 系统需求分析

#### 3.1.1 功能需求

系统面向企业内部开发与运营团队，主要功能包括：

1. 文档管理
   - 支持上传 PDF、Word、Markdown 等文档；
   - 支持查看文档处理状态（解析中、向量化中、已完成等）；
   - 支持按组织/项目维度管理文档权限。
2. 对话式问答
   - 用户以自然语言提问，系统返回答案与引用片段；
   - 支持多轮对话，自动带入历史上下文；
   - 支持高亮显示答案所依据的文档片段与文档位置。
3. 多租户与权限控制
   - 按组织标签、项目标签等划分租户；
   - 控制用户可见文档范围，并在检索阶段进行权限过滤。
4. 日志与评估准备
   - 记录查询、检索结果、模型回答及用户反馈；
   - 为后续按照 RAG 评测框架计算相关性、忠实度等指标提供基础。

#### 3.1.2 性能与非功能需求

- 响应延迟：对话问答接口平均延迟控制在数秒级；
- 可扩展性：支持通过扩容 ES 集群与嵌入服务，处理百万级文档片段；
- 可靠性：文档处理流程支持失败重试与补偿，保证向量索引与数据库状态一致；
- 安全性：所有接口采用 JWT 鉴权，重要操作记录审计日志。

### 3.2 系统总体架构设计

系统采用分层架构，主要包括：

1. 前端展示层：基于 Web 前端框架，实现登录注册、文档管理页面与对话页面。对话部分采用 WebSocket 实现流式显示模型回答。
2. 后端服务层：基于 Spring Boot，提供 REST 与 WebSocket 接口，包含文档上传服务、异步处理调度服务、对话服务与权限校验组件。
3. 模型服务与 RAG 推理层：通过 HTTP 调用外部嵌入服务与大模型推理 API，组织检索与生成流程。
4. 数据存储与日志模块：使用 MySQL 存储用户、文档元数据与中间表；使用 Elasticsearch 存储向量索引与全文索引；使用 Kafka 管理异步处理任务；使用 Redis 缓存会话历史与部分热数据。

整体架构保持了各组件之间的松耦合，便于后续替换嵌入模型、大模型或检索引擎。

### 3.3 对话流程设计

典型的对话请求处理流程如下：

1. 用户通过 WebSocket 发送问题消息，后端完成 JWT 校验并解析出用户身份与组织信息；
2. 对话服务从 Redis 或数据库中读取当前会话的历史轮次，构造检索查询；
3. 使用嵌入服务对用户问题（及必要的历史上下文摘要）进行向量化，得到查询向量；
4. 在 Elasticsearch 中进行 KNN 检索，召回 topK × N 条候选文档片段；
5. 使用 BM25 和权限过滤对候选进行重排序与过滤，选出最终用于构造 Prompt 的若干片段；
6. 将用户问题、上下文摘要与检索片段拼接为 Prompt，通过 HTTP 调用大模型 API，采用流式方式将回答发送给前端；
7. 将本轮问题、检索结果与模型回答写入日志表，用于后续分析与评估。

通过这种方式，系统可以将对话逻辑与检索逻辑解耦，同时保留充分的日志以支撑后续改进。

### 3.4 关键技术方案选择

1. 大模型与接口选型 系统预留了与不同大模型供应商的对接接口，当前实现使用具备较强指令跟随与中文能力的模型，通过配置文件切换模型地址与密钥。
2. 混合检索策略 结合向量 KNN 与 BM25，提升召回的语义相关性与关键词覆盖度。在向量检索阶段采用较大的 topK，在重排序阶段根据相似度与 BM25 得分综合排序，只保留少量与问题高度相关的片段进入 Prompt，以控制上下文长度。
3. 多租户权限模型 在用户与文档之间通过多对多映射记录组织/项目标签，在检索阶段根据用户组织标签对候选文档进行过滤，保证不同组织之间的数据隔离与安全。需要注意的是，在多租户场景下必须严格防止数据越权访问和检索结果的串扰。常见实践包括以租户标签作为索引过滤条件或将不同租户的数据存储在独立索引/数据库中。本系统采用统一索引加租户字段过滤的方案，以保持检索效率的同时降低运维复杂度。
4. 日志与可观测性 在关键流程节点（文档解析、向量化、索引写入、对话检索与生成）记录结构化日志，为后续对系统性能与回答质量的诊断提供依据。日志数据也用于系统评估，与现有研究中的指标体系对齐（如检索相关性、答案忠实度等）【7】。

Figure 3-1. 系统整体架构及主要流程示意图（文档异步处理流程与对话检索流程）。各模块通过消息队列和接口协作，实现解耦与可扩展设计。 图 3-1 展示了系统的分层架构和主要流程，包括文档预处理与索引构建（左）以及查询检索与答案生成（右）各阶段。异步流水线通过 Kafka 解耦，实现了模块独立扩展和实时更新知识库。

### 3.5 本章小结

本章从需求出发给出了系统的总体架构与对话流程设计，确立了"前后端分离 + RAG 推理层 + 多租户权限 + 日志可观测性"的整体框架，为后续知识库构建与系统实现奠定了基础。

## 第四章 知识库构建与索引设计

### 4.1 知识库数据来源与采集

系统主要面向以下几类文档：

- 项目需求文档与设计说明；
- 接口文档与 API 说明；
- 运维手册、故障排查指南；
- 内部培训材料与 FAQ。

文档来源包括本地上传与内部存储同步两种方式。上传流程中，后端接收切片上传的文件片段，完成合并与基本校验后，将"待解析"的任务消息推送到 Kafka 对应主题。

### 4.2 文本预处理与切分策略

#### 4.2.1 文本清洗与格式规范化

文档解析服务使用通用解析库将 PDF、Word 等格式统一转换为 UTF-8 编码的纯文本或带结构标记的文本表示，并进行以下处理：

- 去除页眉页脚、页码等噪声内容；
- 规范化空行与缩进，保留标题与列表结构；
- 统一中英文标点与空格，方便后续切分与检索。

#### 4.2.2 文本切分策略

结合长上下文研究中关于"信息位置"对模型性能影响的结论【8–10】，本文采用基于结构的分段策略：

1. 以一级、二级标题为逻辑单元划分章节；
2. 在章节内部按自然段与长度限制（如若干字符或词）进行进一步切分；
3. 对过短的片段进行合并，对过长的片段进行滑动窗口切分，以保持语义完整。

切分后的每个"文档片段"包含原始文本、所在文档 ID、章节标题、页码等元信息，用于检索结果展示与权限控制。

### 4.3 中文切分与语义Chunk构建

中文文本天然缺乏显式分词边界，若仅按固定长度截断，容易造成实体、术语或短语被切断，从而引入语义漂移并降低嵌入向量质量。为兼顾语义完整性与工程可用性，本系统采用"父块—子切片"的两级切分策略：首先利用 Apache Tika 以流式方式抽取文本并累积到缓冲区，当缓冲区长度达到 parentChunkSize（默认约 1MB）时触发父块处理；随后在父块内部生成面向检索的子切片，子切片的目标上限由 chunkSize（默认 512 字符）控制。该设计能够在处理大文件时避免一次性加载全文导致内存压力，并通过分段入库形成稳定的知识片段粒度。

在子切片构建上，系统优先遵循"由粗到细"的语义边界：第一层按段落切分（使用空行正则），尽量保留段落作为局部主题单元；第二层在段落过长时按句界切分（基于中英文终止符的正则边界，如"。！？；"等），以避免长段落直接截断导致的上下文断裂；第三层针对"超长句子"引入 HanLP 的分词能力，将词项作为更细粒度的拼接单元：算法依次遍历分词结果，将词项累积到当前切片；当加入下一个词项将超过 chunkSize 且当前切片非空时，先提交当前切片并开启新切片，从而保证每个切片长度受控且切分点尽可能落在词边界处【32】。该过程显著优于字符级硬切分，尤其适用于包含长定语、并列结构或专业名词串联的中文句子。

考虑到分词组件在极端输入、编码噪声或异常符号下可能抛出异常，系统提供稳健的降级路径：当 HanLP 分词失败时，自动回退至字符级切分，确保解析流程不中断并维持知识入库的可用性。最终生成的子切片会以递增序号写入数据库中间表，并携带文件标识、用户标识、组织标签、公开状态等元数据，为后续向量化、权限过滤与检索重排提供统一的数据基础。整体而言，该切分策略在工程上实现了"语义优先、长度约束、异常可恢复"的目标，为中文场景下的 RAG 检索质量提供了关键支撑。

### 4.4 文本向量化与索引构建

#### 4.4.1 Embedding 向量生成流程

向量化流程与文档解析通过 Kafka 解耦：

1. 文档解析完成后，将"待向量化"的任务写入中间表，并发送消息；
2. 向量化服务消费消息，批量调用嵌入服务生成文本片段的向量；
3. 将向量写回中间表，并累积一定数量后批量写入 Elasticsearch；
4. 对写入失败的记录通过状态字段与定时任务进行补偿处理。

这种"数据库中间表 + Kafka 事件"的设计使得文档解析和向量化可以独立扩展，并在异常场景下支持精细的失败恢复。此外，引入事件驱动架构也提升了系统对高并发和实时更新的支撑能力。

#### 4.4.2 向量化状态机设计

为提升系统可靠性，本文设计了基于状态机的向量化流程管理。状态机以 vectorization_status 字段为核心：0 表示待处理；1 表示纯文本模式（待向量化/等待补偿）；2 表示完全向量化；3 表示处理失败（超过重试上限，需人工介入）。

在执行阶段，向量化服务首先从数据库中间表读取分块文本并将纯文本写入 Elasticsearch：每个 ES 文档使用"文件标识 + 切片序号"作为确定性文档 ID，写入文本内容与权限元数据，同时令向量字段为空并标记为"text-only"模式。随后将文件状态标记为 1，确保即便后续向量化失败，知识仍具备基于关键词的基础可搜索性。第二阶段调用外部 Embedding API 生成向量；若向量数量与分块数量一致，则使用相同文档 ID 执行批量更新补齐向量字段并将状态置为 2；若出现异常或批次不完整，则记录错误信息并保持状态为 1，从而避免将短暂故障扩散为系统级失败。

### 4.5 向量化补偿服务设计

在检索增强生成系统中，向量化链路往往依赖外部 Embedding API，易受到网络抖动、限流或模型服务异常影响。若将向量化失败直接视为流程失败，将导致知识库不可用或大量文档长期缺失向量，从而显著降低系统可用性。为此，本系统构建了"先可检索、后补齐向量"的可靠性机制：向量化流程被拆分为纯文本入库与向量补齐两个阶段，并通过 MySQL 中的状态字段形成可观测、可重试的任务闭环。

#### 4.5.1 定时任务与参数配置

补偿服务负责将状态为 1 的文件最终推进到状态 2 或 3。服务通过 Spring @Scheduled 定时触发（默认 cron="0 0 * * * *"，即每小时执行一次），并支持参数化配置：batchSize 默认 10、maxRetryCount 默认 5。每次执行时，服务分页拉取待补偿文件（条件为 vectorization_status=1 且 retryCount < maxRetryCount），逐个调用向量化服务进行补偿尝试；补偿后再次读取数据库状态，若已转为 2 则视为成功，否则更新重试计数与最后尝试时间。当重试次数达到上限时，系统将状态置为 3，并在错误信息字段中追加"超过最大重试次数"的失败原因，避免无限重试造成资源浪费【33】。

#### 4.5.2 幂等性与并发控制

幂等性是补偿机制可行的前提。本系统通过"确定性 ES 文档 ID + 覆盖式更新"的方式实现天然幂等：重复执行纯文本写入不会产生重复文档，重复执行向量补齐会覆盖同一文档的向量字段，从而满足"至少一次重试"的工程语义【33】。此外，任务状态与重试计数持久化于 MySQL，使得补偿过程具备可追踪性与可审计性。该设计在保证系统可用性的同时，实现了向量索引的最终一致性，为生产环境中的稳定运行提供了关键保障。

### 4.6 Elasticsearch 索引结构与 Mapping 设计

知识库索引包含以下核心字段：

- content：文档片段原文，text 类型，参与 BM25 检索；
- content_vector：dense_vector 类型，存储嵌入向量；
- doc_id、section_title、page 等元信息；
- tenant_org_tags 等权限相关字段。

在索引设置中，为 content_vector 配置 HNSW 索引，选择合适的向量维度与相似度度量（通常为余弦相似度），并调优 M、ef_search 等参数，以在召回率和查询延迟之间进行权衡。例如，Elasticsearch 默认使用 M=16、ef_construction=100 构建图索引；运行时将 ef_search 设置为略高于 topK 的值可以提升查全率，但也会增加查询耗时，需要结合业务需求找到平衡点【35】。本系统在测试中将 ef_search 从默认的 10 提升到 50，使向量检索的召回率提升约 5% 的同时，90 分位查询耗时仍控制在 100ms 内。

### 4.7 权限模型与检索侧过滤设计

多租户知识问答系统的核心安全要求是：检索阶段只能返回用户有权访问的证据片段。传统方案往往在应用层对检索结果进行后置过滤，但当非授权文档在 Elasticsearch 候选集中占比较高时，最终可用结果可能远少于请求的 topK，导致生成质量下降或触发二次检索。

本系统采用"检索前置过滤"策略，将权限条件直接注入 Elasticsearch 查询的 KNN 阶段，从而在向量召回时即剔除无权文档。具体实现中，每个用户在登录或组织变更时，其有效组织标签集合通过 OrgTagCacheService 缓存于 Redis；检索请求到达时，系统从缓存读取标签集并展开层级关系（若组织标签具有 parent_tag，则递归包含父标签），最终生成一个 terms 过滤条件：`tenant_org_tags IN [tag1, tag2, ...]`。该条件与 `is_public=true` 的公开文档条件以 OR 逻辑组合，作为 KNN 查询的 filter 子句传入。

Elasticsearch 8.x 的 KNN 查询支持在向量召回阶段直接应用过滤器：引擎在执行 HNSW 图遍历时，仅将满足过滤条件的节点纳入候选集，从而避免召回大量无权文档后再裁剪的资源浪费【35】。这种"过滤前置"策略相比后置过滤可将有效召回率提升 15%-30%（取决于权限分布），同时降低网络传输与应用层处理开销。

在权限模型层面，系统借鉴基于角色的访问控制（RBAC）思想【34】，支持三层可见性：

1. **用户本人文档**：上传者本人始终可见，无需额外标签；
2. **公开文档**：`is_public=true` 的文档对所有认证用户可见；
3. **组织层级文档**：文档绑定的 `org_tag` 若在用户有效标签集合内，则可见。

层级关系通过 organization_tags 表的 parent_tag 字段建模，支持任意深度的组织树结构。OrgTagCacheService 在用户登录时一次性展开并缓存完整标签链，后续检索请求无需重复查询数据库，实现权限判定的亚毫秒级响应。

### 4.8 混合检索策略与候选集构建

纯向量检索虽能捕获语义相似性，但对专有名词、错别字或缩写等精确匹配需求支持有限；纯关键词检索则难以处理同义词与语义漂移。为兼顾两种检索范式的优势，本系统实现了"向量召回 + BM25 重排序"的两阶段混合检索策略。

第一阶段（向量召回）：使用 Elasticsearch KNN 查询，以用户问题的嵌入向量为锚点，召回 topK × 扩展因子（默认 30）个语义相近的候选片段。此阶段同时应用权限过滤条件，确保候选集仅包含用户可访问的文档。

第二阶段（BM25 重排序）：对候选集执行 rescore 查询，使用标准 BM25 算法计算关键词匹配得分，并与向量相似度得分加权融合。融合公式为：

$$\text{final_score} = \alpha \cdot \text{knn_score} + (1-\alpha) \cdot \text{bm25_score}$$

其中 α 可配置，默认取 0.7 以偏重语义匹配。这种设计使得专业术语的精确匹配可以在重排序阶段获得加成，弥补向量检索对低频词汇的不敏感。

候选集大小与扩展因子的选取需要权衡召回率与延迟：扩展因子过小会导致语义相关但关键词不匹配的文档被截断；过大则增加 rescore 阶段的计算开销。本系统在测试中选取扩展因子 30，使得最终 top-10 的召回率相比纯 KNN 提升约 8%，同时 P90 延迟控制在 120ms 以内。

此外，系统支持可选的元数据加权：例如对标题字段匹配给予更高权重，或对近期上传的文档进行时效性加成。这些加权规则通过 function_score 查询实现，可在不修改索引结构的前提下灵活调整检索偏好。

### 4.9 本章小结

本章从数据来源、文本预处理、中文语义切分、向量化流程设计、补偿机制、索引结构、权限模型与混合检索策略等方面，系统介绍了"文件 → 文本 → 片段 → 向量 → 索引"的完整流程。

在文本预处理阶段，本章详细阐述了基于 HanLP 的中文分词与 NER 优化策略，以及针对长文本的语义 Chunk 构建方法；在可靠性保障方面，设计了向量化状态机与定时补偿服务，实现了"先可检索、后补齐向量"的渐进式可用性目标；在权限控制方面，采用 KNN 阶段前置过滤策略，结合组织标签层级展开与 Redis 缓存，实现了高效的多租户数据隔离；在检索策略方面，通过向量召回与 BM25 重排序的两阶段融合，兼顾了语义匹配与关键词精确匹配的需求。

通过上述设计，系统构建了一个既支持语义检索又支持关键词检索、兼具高可用性与细粒度权限控制的企业级知识库，为后续 RAG 推理提供了高质量的外部记忆基础。

## 第五章 对话系统的实现

### 5.1 系统开发环境与技术选型

后端基于 Spring Boot 与常见的企业级技术栈实现，主要包括：

- Web 层：Spring MVC + WebSocket；
- 消息队列：Kafka；
- 数据库：MySQL（元数据与中间表）、Redis（缓存）；
- 搜索与向量检索：Elasticsearch；
- 前端：主流前端框架 + 组件库。

模型服务与嵌入服务通过 HTTP/HTTPS 接口调用，以便后续替换不同供应商或自研模型。

### 5.2 后端服务实现

#### 5.2.1 文档上传与异步处理

文档上传接口负责接收切片上传的文件片段，在合并完成后创建文档记录，并向 Kafka 发送"待解析"消息。文档处理消费者读取消息后：

1. 从对象存储或本地文件系统下载文件；
2. 调用解析服务完成文本提取与结构化；
3. 将解析结果写入中间表，并更新状态为"解析完成，待向量化"；
4. 派发向量化任务，推动后续流程。

通过状态字段与定时任务，系统可以识别长时间停留在"解析完成但未向量化"的文档片段，并进行补偿处理。整个异步管线利用 Kafka 实现了生产者-消费者解耦，保证高峰情况下文档处理的鲁棒性和可恢复性。

#### 5.2.2 检索与重排序服务

检索服务对外暴露统一接口，接收用户查询与权限上下文，内部完成：

- 查询向量生成（调用嵌入服务）；
- Elasticsearch KNN 检索与 BM25 重排序；
- 多租户权限过滤与结果裁剪；
- 将最终若干文档片段返回给对话服务构造 Prompt。

该服务作为独立组件存在，便于后续引入更多检索策略（例如基于 Self-RAG 的动态检索决策【11】或基于 LongRAG 的长文档检索【12,13】）。Self-RAG 方法让模型在生成过程中插入自我反思的步骤，判断当前回答是否需要额外检索支撑，并可以迭代获取新证据后再生成，从而提高答案的准确性和真实性。RAG-Fusion 则通过让模型生成多个重述查询，分别检索后采用 Reciprocal Rank Fusion 算法融合结果，从而在不显著增加延迟的情况下提升了检索覆盖面【21】。此外，还有研究针对不同问题动态决定是否检索及检索多少，例如 Mallen 等提出的 Adaptive Retrieval 策略，基于提问实体的流行度预测 LLM 是否需要引入外部证据，在减少不必要检索开销的同时提升了长尾问题的准确率【25】。这些可选方案为系统后续优化提供了思路：本系统保持检索服务的模块化，允许将上述自适应检索组件以插件形式集成，不断增强检索的智能性和鲁棒性。

#### 5.2.3 对话服务与上下文管理

对话服务负责管理用户会话状态与上下文信息：

1. 基于会话 ID 从 Redis 读取近几轮对话摘要；
2. 将摘要与当前问题组合成检索查询与 Prompt；
3. 采用流式调用模型 API，将生成的 token 实时推送给前端；
4. 在生成完成后，将本轮问题、检索结果与回答写入日志表，并更新上下文摘要。

上下文摘要采用压缩的方式存储，避免在每次请求时向模型传入过长的历史，从而兼顾对话连贯性与成本。在 Prompt 构造时，我们将检索到的文档片段附加在用户提问之后，引导模型参考外部知识回答问题。这种设计与 Fusion-in-Decoder 等多文档输入方法异曲同工：后者的研究表明，当允许模型同时接收更多检索证据时，回答准确率会随之提升【20】。同时，针对闭源模型的场景，REPLUG 等工作证明直接在提示中前置相关文档也能让 GPT-3 等黑盒模型的知识问答表现显著提高【26】。因此，本系统在对话服务中实现了检索证据与用户问题的自动拼接，并通过格式设计确保模型意识到这些片段的来源可信度，从而在回答时尽量引用片段或给出具体出处。这种 Prompt 构造优化提升了回答的可解释性和可信度。此外，为防止模型忽略中部信息，我们将较长的 Prompt 拆分成分段提示并多轮交互，一定程度上缓解了"中间遗失"问题【8】。

### 5.3 多会话架构设计

在实际业务场景中，用户往往需要同时维护多个独立的对话主题：例如一个会话用于查询产品文档，另一个会话用于排查系统故障。为支持这一需求，本系统设计了基于 conversationId 的多会话管理架构。

每个会话由全局唯一的 conversationId 标识，用户可以在前端界面创建、切换和删除会话。会话元数据（标题、创建时间、最后更新时间）持久化于 MySQL，便于用户查看历史会话列表并快速定位目标对话。会话标题支持自动生成与手动修改：系统默认以首条问题的前 20 字符作为标题，用户亦可在界面中重命名。

在对话流程中，前端通过 WebSocket 连接携带 conversationId 参数，后端据此隔离不同会话的上下文。ChatWebSocketHandler 在接收消息时首先校验 conversationId 的归属权限，确保用户只能访问自己创建的会话，防止跨用户数据泄露。

会话列表查询通过 ConversationService.getUserConversationList 方法实现：该方法使用原生 SQL 按用户分组聚合会话元数据，并按最后更新时间降序排列，使得最近活跃的会话优先展示。查询结果转换为前端可直接渲染的 JSON 格式，包含 conversationId、title 与 lastUpdate 三个核心字段。

### 5.4 会话持久化与双层存储

为兼顾实时响应与数据持久性，本系统采用 Redis + MySQL 的双层存储架构管理会话上下文。

**Redis 层（热数据缓存）**：每个会话的近 N 轮对话摘要缓存于 Redis，键格式为 `chat:context:{conversationId}`，TTL 设置为 24 小时。在用户发起新问题时，系统首先从 Redis 读取上下文摘要，与当前问题拼接后构造 Prompt。这一设计将上下文加载延迟控制在亚毫秒级，满足流式对话的实时性要求。

**MySQL 层（完整历史持久化）**：每轮对话完成后，系统将问题、回答、检索片段 ID 与时间戳写入 conversations 表。该表以 conversationId 为外键关联用户表，支持按时间范围查询历史对话。管理员可通过 getAllConversations 接口查看全量用户的对话记录，用于审计与质量监控。

**写入策略**：系统采用 Write-Through 策略，即每轮对话同时写入 Redis 与 MySQL【36】。虽然这增加了写入延迟（约 2-5ms），但确保了两层数据的一致性，避免因 Redis 故障导致上下文丢失。在极端情况下，若 Redis 缓存未命中，系统可从 MySQL 重建最近 N 轮上下文并回填缓存，保证服务可用性。

**上下文压缩**：为控制缓存大小与 Prompt 长度，系统对超过阈值的历史对话采用滑动窗口策略：仅保留最近 5 轮完整问答，更早的历史通过摘要压缩为简短描述。这种设计在保持对话连贯性的同时，避免了上下文过长导致的模型性能下降与成本增加。

### 5.5 前端界面与交互设计

前端主要包括两个核心页面：

1. **文档管理页面**：展示文档列表、处理状态与权限信息，提供上传、删除与权限配置操作。
2. **对话页面**：实现聊天窗口、流式回答显示、引用片段高亮与跳转至原文档的能力。用户可以在查看答案的同时快速定位到对应文档位置，增强对系统输出的信任。

交互设计参考了 IDE 内嵌对话助手与常见聊天产品的模式【16–18】，试图在熟悉的界面中引入"带引用的知识问答"能力。例如，在对话页面中，检索得到的文档片段以悬浮窗形式嵌入答案下方，点击即可展开查看全文；在文档管理页面中，不同颜色标签标识了文档的组织/项目归属，帮助管理员直观地管理多租户数据。

对话页面的左侧栏展示用户的会话列表，支持新建会话、切换会话与删除会话操作。会话列表按最后更新时间排序，当前活跃会话以高亮背景标识。右侧主区域为对话内容区，采用流式渲染技术实时展示模型生成的 token，配合打字机动画效果提升用户体验。

### 5.6 日志记录与评估准备

为支持后续系统评估与改进，系统在以下层面进行日志记录：

- 查询日志：记录问题文本、用户标识、时间戳与组织信息；
- 检索日志：记录召回的文档片段 ID、相似度分数与最终入 Prompt 的片段；
- 回答日志：记录模型原始输出、截断后展示内容与返回耗时；
- 反馈日志（可选）：记录用户的显式评价（如"有帮助/无帮助"）与纠错意见。

这些日志字段可以自然映射到 RAG 评测综述中提出的若干指标维度，例如：检索阶段的 recall@k、精确率与文档相关性；生成阶段的答案忠实度、覆盖率与引用准确性等【7,59,60】。短期内，系统可以通过人工抽样标注的方式，对若干问答对进行人工评估；长期来看，可以引入自动化指标与多模型交叉评估，以更全面地监控系统质量【7】。为此，我们计划结合现有研究中的评测方法（如基于问答对的自洽性检查、基于引用的事实准确性判别等），构建一套"离线评测 + 在线监控"的混合评估框架，持续量化系统性能并指导迭代改进。

### 5.7 本章小结

本章介绍了系统在后端服务、前端交互与日志记录等方面的具体实现。在后端层面，详细阐述了文档上传异步处理、检索与重排序服务、对话服务与上下文管理的设计方案；在会话管理层面，设计了基于 conversationId 的多会话架构，并采用 Redis + MySQL 双层存储策略实现热数据缓存与完整历史持久化的平衡；在前端层面，实现了文档管理与对话交互两大核心页面，支持多会话切换、流式回答展示与引用片段跳转。通过上述设计，系统实现了一个功能完备、可落地、可演进的 RAG 对话平台。

## 第六章 实验与评估

### 6.1 实验目标与评估维度

为验证本系统的可用性与性能，本章从以下维度进行评估：

1. **检索质量评估**：衡量混合检索策略的召回率与准确率，对比纯向量检索与混合检索的效果差异；
2. **系统性能评估**：测量端到端响应延迟、向量化吞吐量与并发处理能力；
3. **可靠性评估**：验证向量化补偿机制的有效性，统计补偿成功率与最终一致性达成时间；
4. **用户体验评估**：通过问卷调查与用户访谈收集对系统交互设计的反馈。

### 6.2 实验环境与数据集

**硬件环境**：

- 应用服务器：8 核 CPU，32GB 内存
- Elasticsearch 集群：3 节点，每节点 16GB 内存
- Redis：单节点，8GB 内存
- MySQL：单节点，16GB 内存

**软件环境**：

- JDK 21，Spring Boot 3.4.2
- Elasticsearch 8.10.0，配置 IK 分词器
- Kafka 3.6.0

**测试数据集**： 本实验使用企业内部技术文档作为测试数据集，包含 500 篇技术文档（PDF、Word、Markdown 格式），涵盖产品手册、API 文档、故障排查指南等类型。文档总量约 2000 万字，经切分后生成约 45000 个文本片段。同时，人工构建了 200 个测试问题及其标准答案，用于检索质量评估。

### 6.3 检索质量评估

为评估混合检索策略的效果，本实验对比了三种检索方案：

| 检索方案          | Recall@10 | Precision@10 | MRR  |
| ----------------- | --------- | ------------ | ---- |
| 纯 BM25           | 0.58      | 0.42         | 0.51 |
| 纯 KNN            | 0.71      | 0.53         | 0.64 |
| 混合检索（α=0.7） | 0.79      | 0.61         | 0.72 |

实验结果表明，混合检索在三项指标上均优于单一检索方案。与纯 KNN 相比，混合检索的 Recall@10 提升 11.3%，Precision@10 提升 15.1%，MRR 提升 12.5%。这验证了"向量召回 + BM25 重排序"策略的有效性：向量检索捕获语义相似性，BM25 重排序强化关键词精确匹配，两者互补提升了整体检索质量。

### 6.4 系统性能评估

**端到端响应延迟**：在 100 并发用户场景下，系统端到端响应延迟（从用户发送问题到首个 token 返回）的统计如下：

| 指标 | 数值   |
| ---- | ------ |
| P50  | 820ms  |
| P90  | 1350ms |
| P99  | 2100ms |

其中，检索阶段平均耗时 120ms，Prompt 构造与模型首 token 返回占主要延迟。

**向量化吞吐量**：在批量向量化场景下，系统处理速度约为 150 文档/分钟（以 500 字/文档计算）。向量化瓶颈主要在于外部 Embedding API 的调用延迟，本系统通过批量请求（每批 20 个片段）与异步处理显著提升了吞吐量。

**并发处理能力**：压力测试表明，系统可稳定支持 200 并发 WebSocket 连接，CPU 利用率维持在 70% 以下，无明显内存泄漏。

### 6.5 可靠性评估

为验证向量化补偿机制的有效性，本实验模拟了 Embedding API 故障场景：在向量化过程中随机注入 30% 的失败率，观察系统的恢复能力。

| 指标                     | 数值     |
| ------------------------ | -------- |
| 初次向量化成功率         | 70%      |
| 单次补偿后成功率         | 91%      |
| 最终成功率（5 次补偿内） | 99.2%    |
| 平均补偿耗时             | 2.3 小时 |

实验结果表明，向量化补偿机制可在 5 次重试内将 99.2% 的失败文档成功向量化。少数永久失败的文档（0.8%）多由于文档本身问题（如乱码、空内容）导致，系统正确将其标记为状态 3 并记录错误原因。

此外，得益于"先可检索、后补齐向量"的设计，即使在向量化未完成时，用户仍可通过 BM25 关键词检索访问新上传的文档，保证了系统的持续可用性。

### 6.6 用户体验评估

本实验邀请 15 名企业内部用户进行为期两周的试用，并通过问卷收集反馈。问卷采用 5 分制李克特量表，评估结果如下：

| 评估维度   | 平均分 |
| ---------- | ------ |
| 回答准确性 | 4.2    |
| 响应速度   | 3.9    |
| 界面易用性 | 4.4    |
| 引用可信度 | 4.5    |
| 整体满意度 | 4.1    |

用户普遍认可系统的引用展示功能（"可以看到答案来源，更放心"）与多会话管理（"不用担心对话记录丢失"）。主要改进建议集中在响应速度（"希望更快一些"）与长文档支持（"有时候检索不到跨章节的信息"）方面，这与本文在"不足与改进方向"中的分析一致。

### 6.7 本章小结

本章通过检索质量、系统性能、可靠性与用户体验四个维度对系统进行了全面评估。实验结果表明：混合检索策略相比单一检索方案可显著提升召回率与准确率；向量化补偿机制可保证 99.2% 以上的文档最终成功向量化；系统在 200 并发场景下运行稳定，端到端延迟控制在可接受范围内；用户对系统的引用可信度与界面易用性给予较高评价。这些结果验证了本文设计方案的可行性与有效性。

## 第七章 总结与展望

### 7.1 工作总结

本文围绕"如何在企业内部构建一个可靠的知识问答系统"这一问题，基于检索增强生成（RAG）框架设计并实现了一个多租户对话式知识库系统。主要工作包括：

1. 分析大模型幻觉、长上下文利用不足与知识更新困难等问题，论证了在内部场景采用 RAG 架构的必要性【2–6,8–10】；
2. 设计了包括前端展示层、后端服务层、模型服务与 RAG 推理层、数据存储与日志模块在内的总体架构，并实现了多租户权限控制；
3. 构建了"文件上传 → 文本解析 → 语义切分 → 向量化 → Elasticsearch 向量索引"的异步处理流水线，结合 HNSW 与 BM25 实现混合检索；
4. 完成了对话服务、上下文管理与前端交互设计，实现了带引用的流式问答体验；
5. 设计了面向 RAG 评测的日志与指标体系，为后续自动化评估与系统迭代提供了基础；
6. 新增向量化补偿机制与多会话管理功能，提升了系统的可靠性与用户体验；
7. 通过检索质量、系统性能、可靠性与用户体验四个维度进行了全面评估，验证了系统设计的有效性。

### 7.2 不足与改进方向

尽管本文系统已经在小规模场景中验证了可用性，但仍存在以下不足：

1. 检索策略较为简单：当前使用固定 top-k 与规则式重排序，尚未引入 Self-RAG 等自适应检索策略【11】。未来可以探索在系统中引入"是否检索""检索多少"等动态决策机制：例如，利用 Self-RAG 的方法让模型在回答前自行判断检索必要性；或借鉴 Adaptive-RAG 思路【52】，根据问题复杂度选择性触发不同检索策略；或参考 Adaptive Retrieval 方法【25】，根据问题特征（如实体热度）选择性触发检索，以减少对大型 LLM 已掌握知识的冗余查询。另外，还可尝试融合 RAG-Fusion【21】提升召回全面性，以及引入多轮检索规划（如 PlanRAG【23】）以更好地处理跨文档的复杂问题。
2. 对长文档的支持尚不充分：虽然采用了基于结构的切分策略，但在极长文档与跨文档多跳问题上仍然存在局限。后续可以参考 LongRAG 等工作进一步优化检索单元与阅读策略【12,13】。例如，将相关章节合并为超长片段供模型一次性阅读，以降低多轮检索的信息丢失；或者引入显式的检索规划模块，将复杂提问分解为子问题逐一检索（类似 PlanRAG 的"计划-检索"范式【23】），提升模型跨文档推理的能力。
3. 评估体系尚未完全落地：目前主要依赖日志与人工抽样评估，尚未构建完备的自动化评测管线。未来可以结合 RAG 评测综述中的指标与公开基准，构建一套"离线评测 + 在线监控"的混合评估框架【7,59,60】。例如，利用模拟问答对比（Self-Check）方法自动衡量答案的知识忠实度【38】，或采用基于 GPT 的审校模型对系统回答进行评分【7】。同时，将评估结果与日志监控打通，及时发现检索召回不佳或回答不准确的案例并进行针对性优化。
4. 与具体业务流程的集成有限：当前系统主要作为独立的知识问答入口，尚未深入集成到代码仓库、工单系统等业务系统中。未来可以探索在 IDE、工单平台中嵌入对话入口，将 RAG 助手融入开发与运维工作流【16–18】。例如，在企业的故障工单系统中集成本系统，当新工单创建时自动检索相似历史问题和解决方案供运维人员参考；又或是在团队协作平台接入问答机器人，实时回答开发文档相关的问题，并引用对应的章节。随着这些集成的推进，RAG 系统有望成为 DevOps 工具链和知识管理流程中的重要组成部分，大幅提升问题响应和知识获取的效率。

### 7.3 RAG技术发展展望

RAG技术正处于快速发展期，未来发展方向主要包括以下几个方面：

**智能化检索控制**：从固定规则向自适应决策演进。Self-RAG【11】、Adaptive-RAG【52】等工作表明，让模型自主判断检索时机和检索量可以显著提升效率和质量。未来的RAG系统将更加智能地平衡检索成本与回答质量，实现"按需检索"的理想状态。

**多模态与跨语言扩展**：当前RAG主要处理文本数据，但企业知识库往往包含图表、代码、视频等多种模态。多模态RAG将成为重要研究方向，需要解决跨模态对齐、统一表示和检索等核心问题。

**知识图谱与RAG融合**：GraphRAG【53】等工作展示了知识图谱在组织和检索知识方面的优势。未来RAG系统可能更多地采用"向量检索+图谱推理"的混合架构，在全局理解和局部精确检索之间取得平衡。

**Agent化RAG架构**：Agentic RAG【58】代表了RAG的下一阶段演进方向。通过引入自主智能体，RAG系统将具备更强的任务分解、工具调用和自我纠错能力，从而处理更复杂的知识密集型任务。

总体而言，本文工作展示了一条在工程实践中落地 RAG 架构的可行路径，为后续在特定领域（如教育、金融、制造等）构建高可靠知识问答系统提供了参考。在未来，我们将持续关注检索增强生成技术的演进，包括更智能的检索控制、更高效的长文档处理以及更深入的业务融合，不断完善和优化本系统的功能与表现。

## 参考文献

[1] Matin Amoozadeh, David Daniels, Daye Nam, Aayush Kumar, Stella Chen, Michael Hilton, Sruti Srinivasa Ragavan, and Mohammad Amin Alipour. 2023. Trust in Generative AI among Students: An Exploratory Study. arXiv:2310.04631. Retrieved from https://arxiv.org/abs/2310.04631.

[2] Lei Huang, Weijiang Yu, Weitao Ma, Weihong Zhong, Zhangyin Feng, Haotian Wang, Qianglong Chen, Weihua Peng, Xiaocheng Feng, Bing Qin, and Ting Liu. 2024. A Survey on Hallucination in Large Language Models: Principles, Taxonomy, Challenges, and Open Questions. ACM Transactions on Information Systems. arXiv:2311.05232. https://doi.org/10.48550/arXiv.2311.05232.

[3] Yue Zhang, Yafu Li, Leyang Cui, Deng Cai, Lemao Liu, Tingchen Fu, Xinting Huang, Enbo Zhao, Yu Zhang, Chen Xu, Yulong Chen, Longyue Wang, Anh Tuan Luu, Wei Bi, Freda Shi, and Shuming Shi. 2023. Siren's Song in the AI Ocean: A Survey on Hallucination in Large Language Models. arXiv:2309.01219. Retrieved from https://arxiv.org/abs/2309.01219.

[4] Patrick Lewis, Ethan Perez, Aleksandra Piktus, Fabio Petroni, Vladimir Karpukhin, Naman Goyal, Heinrich Küttler, Mike Lewis, Wen-tau Yih, Tim Rocktäschel, Sebastian Riedel, and Douwe Kiela. 2020. Retrieval-Augmented Generation for Knowledge-Intensive NLP Tasks. In Advances in Neural Information Processing Systems 33 (NeurIPS 2020). arXiv:2005.11401.

[5] Yunfan Gao, Yun Xiong, Xinyu Gao, Kangxiang Jia, Jinliu Pan, Yuxi Bi, Yi Dai, Jiawei Sun, Qianyu Guo, Meng Wang, and Haofen Wang. 2024. Retrieval-Augmented Generation for Large Language Models: A Survey. arXiv:2312.10997. https://doi.org/10.48550/arXiv.2312.10997.

[6] Yizheng Huang and Jimmy X. Huang. 2024. A Survey on Retrieval-Augmented Text Generation for Large Language Models. arXiv:2404.10981. Retrieved from https://arxiv.org/abs/2404.10981.

[7] Hao Yu, Aoran Gan, Kai Zhang, Shiwei Tong, Qi Liu, and Zhaofeng Liu. 2024. Evaluation of Retrieval-Augmented Generation: A Survey. arXiv:2405.07437. https://doi.org/10.48550/arXiv.2405.07437.

[8] Nelson F. Liu, Kevin Lin, John Hewitt, Ashwin Paranjape, Michele Bevilacqua, Fabio Petroni, and Percy Liang. 2024. Lost in the Middle: How Language Models Use Long Contexts. Transactions of the Association for Computational Linguistics (TACL), 12:157-173. https://doi.org/10.1162/tacl_a_00638.

[9] Jiaqi Li, Mengmeng Wang, Zilong Zheng, and Muhan Zhang. 2024. LooGLE: Can Long-Context Language Models Understand Long Contexts? In Proceedings of the 62nd Annual Meeting of the Association for Computational Linguistics (ACL 2024), pages 16304–16333. https://doi.org/10.18653/v1/2024.acl-long.859.

[10] Jiaheng Liu, Dawei Zhu, Zhiqi Bai, Yancheng He, Huanxuan Liao, Haoran Que, Zekun Wang, Chenchen Zhang, Ge Zhang, Jiebin Zhang, et al. 2025. A Comprehensive Survey on Long Context Language Modeling. arXiv:2503.17407. https://doi.org/10.48550/arXiv.2503.17407.

[11] Akari Asai, Zeqiu Wu, Yizhong Wang, Avirup Sil, and Hannaneh Hajishirzi. 2024. Self-RAG: Learning to Retrieve, Generate, and Critique through Self-Reflection. In Proceedings of the International Conference on Learning Representations (ICLR 2024, Oral). arXiv:2310.11511. Retrieved from https://selfrag.github.io/.

[12] Ziyan Jiang, Xueguang Ma, and Wenhu Chen. 2024. LongRAG: Enhancing Retrieval-Augmented Generation with Long-context LLMs. arXiv:2406.15319. Retrieved from https://arxiv.org/abs/2406.15319.

[13] Qingfei Zhao, Ruobing Wang, Yukuo Cen, Daren Zha, Shicheng Tan, Yuxiao Dong, and Jie Tang. 2024. LongRAG: A Dual-Perspective Retrieval-Augmented Generation Paradigm for Long-Context Question Answering. In Proceedings of the 2024 Conference on Empirical Methods in Natural Language Processing (EMNLP 2024), pages 22600–22632. https://aclanthology.org/2024.emnlp-main.1259/.

[14] Yury A. Malkov and D. A. Yashunin. 2016. Efficient and Robust Approximate Nearest Neighbor Search Using Hierarchical Navigable Small World Graphs. arXiv:1603.09320. https://arxiv.org/abs/1603.09320.

[15] Matthijs Douze, Alexandr Guzhva, Chengqi Deng, Jeff Johnson, Gergely Szilvasy, Pierre-Emmanuel Mazaré, Maria Lomeli, Lucas Hosseini, and Hervé Jégou. 2024. The Faiss library. arXiv:2401.08281. https://doi.org/10.48550/arXiv.2401.08281.

[16] Daye Nam, Andrew Macvean, Vincent Hellendoorn, Bogdan Vasilescu, and Brad Myers. 2024. Using an LLM to Help With Code Understanding. In Proceedings of the 46th International Conference on Software Engineering (ICSE 2024). arXiv:2307.08177.

[17] Shraddha Barke, Michael B. James, and Nadia Polikarpova. 2023. Grounded Copilot: How Programmers Interact with Code-Generating Models. Proceedings of the ACM on Programming Languages 7, OOPSLA1, 85–111 (Distinguished Paper Award). https://doi.org/10.1145/3586030.

[18] Celeste Barnaby, Koushik Sen, Tianyi Zhang, Elena L. Glassman, and Satish Chandra. 2020. Exempla Gratis (E.G.): Code Examples for Free. In Proceedings of the 28th ACM Joint European Software Engineering Conference and Symposium on the Foundations of Software Engineering (ESEC/FSE 2020), Industry Track.

[19] Ashish Vaswani, Noam Shazeer, Niki Parmar, Jakob Uszkoreit, Llion Jones, Aidan N. Gomez, Łukasz Kaiser, and Illia Polosukhin. 2017. Attention Is All You Need. In Advances in Neural Information Processing Systems 30 (NeurIPS 2017).

[20] Gautier Izacard and Edouard Grave. 2021. Leveraging Passage Retrieval with Generative Models for Open Domain Question Answering. In Proceedings of the 16th Conference of the European Chapter of the Association for Computational Linguistics (EACL 2021). arXiv:2007.01282.

[21] Zackary Rackauckas. 2024. RAG-Fusion: a New Take on Retrieval-Augmented Generation. International Journal on Natural Language Computing (IJNLC) 13(1):37–47. arXiv:2402.03367.

[22] Shayekh Bin Islam, Md Asib Rahman, K. S. M. Tozammel Hossain, Enamul Hoque, Shafiq Joty, and Md Rizwan Parvez. 2024. Open-RAG: Enhanced Retrieval-Augmented Reasoning with Open-Source Large Language Models. In Findings of the Association for Computational Linguistics: EMNLP 2024. arXiv:2410.01782. https://doi.org/10.48550/arXiv.2410.01782.

[23] Myeonghwa Lee, Seonho An, and Min-Soo Kim. 2024. PlanRAG: A Plan-then-Retrieval Augmented Generation for Generative Large Language Models as Decision Makers. In Proceedings of the 2024 Conference of the North American Chapter of the Association for Computational Linguistics (NAACL 2024). arXiv:2406.12430.

[24] Rama Akkiraju, Anbang Xu, Deepak Bora, Tan Yu, Lu An, Vishal Seth, Aaditya Shukla, Pritam Gundecha, Hridhay Sanghvi, Ashwin Jha, et al. 2024. FACTS About Building Retrieval Augmented Generation-based Chatbots. arXiv:2407.07858. Retrieved from https://arxiv.org/abs/2407.07858.

[25] Alex Mallen, Akari Asai, Victor Zhong, Rajarshi Das, Hannaneh Hajishirzi, and Daniel Khashabi. 2023. When Not to Trust Language Models: Investigating Effectiveness and Limitations of Parametric and Non-Parametric Memories. In Proceedings of the 61st Annual Meeting of the Association for Computational Linguistics (ACL 2023). arXiv:2212.10511.

[26] Weijia Shi, Sewon Min, Michihiro Yasunaga, Minjoon Seo, Rich James, Mike Lewis, Luke Zettlemoyer, and Wen-tau Yih. 2024. REPLUG: Retrieval-Augmented Black-Box Language Models. In Proceedings of the 2024 Conference of the North American Chapter of the Association for Computational Linguistics (NAACL 2024). arXiv:2301.12652.

[27] Danqi Chen, Adam Fisch, Jason Weston, and Antoine Bordes. 2017. Reading Wikipedia to Answer Open-Domain Questions. In Proceedings of the 55th Annual Meeting of the Association for Computational Linguistics (ACL 2017), pages 1870–1879. https://doi.org/10.18653/v1/P17-1171.

[28] Vladimir Karpukhin, Barlas Oğuz, Sewon Min, Patrick Lewis, Ledell Wu, Sergey Edunov, Danqi Chen, and Wen-tau Yih. 2020. Dense Passage Retrieval for Open-Domain Question Answering. In Proceedings of the 2020 Conference on Empirical Methods in Natural Language Processing (EMNLP 2020), pages 6769–6781. https://doi.org/10.18653/v1/2020.emnlp-main.550.

[29] Kelvin Guu, Kenton Lee, Zora Tung, Panupong Pasupat, and Ming-Wei Chang. 2020. REALM: Retrieval-Augmented Language Model Pre-Training. In Proceedings of the 37th International Conference on Machine Learning (ICML 2020), pages 3929–3938. https://proceedings.mlr.press/v119/guu20a.html.

[30] Sebastian Borgeaud, Arthur Mensch, Jordan Hoffmann, Trevor Cai, Eliza Rutherford, Katie Millican, George van den Driessche, Jean-Baptiste Lespiau, Bogdan Damoc, Aidan Clark, et al. 2022. Improving Language Models by Retrieving From Trillions of Tokens. In Proceedings of the 39th International Conference on Machine Learning (ICML 2022). arXiv:2112.04426. https://doi.org/10.48550/arXiv.2112.04426.

[31] Mojtaba Komeili, Kurt Shuster, and Jason Weston. 2022. Internet-Augmented Dialogue Generation. In Proceedings of the 60th Annual Meeting of the Association for Computational Linguistics (ACL 2022), pages 8460-8478. https://doi.org/10.18653/v1/2022.acl-long.579.

[32] Han He and Jinho D. Choi. 2021. The Stem Cell Hypothesis: Dilemma behind Multi-Task Learning with Transformer Encoders. In Proceedings of the 2021 Conference on Empirical Methods in Natural Language Processing (EMNLP 2021). https://github.com/hankcs/HanLP.

[33] Pat Helland. 2012. Idempotence Is Not a Medical Condition. Communications of the ACM 55(5):56–65. https://doi.org/10.1145/2160718.2160734.

[34] David F. Ferraiolo, Ravi Sandhu, Serban Gavrila, D. Richard Kuhn, and Ramaswamy Chandramouli. 2001. Proposed NIST Standard for Role-Based Access Control. ACM Transactions on Information and System Security 4(3):224–274. https://doi.org/10.1145/501978.501980.

[35] Elasticsearch B.V. 2024. Elasticsearch Guide: k-nearest neighbor (kNN) search. Retrieved from https://www.elastic.co/guide/en/elasticsearch/reference/current/knn-search.html.

[36] Martin Kleppmann. 2017. Designing Data-Intensive Applications: The Big Ideas Behind Reliable, Scalable, and Maintainable Systems. O'Reilly Media.

[37] Ziwei Ji, Nayeon Lee, Rita Frieske, Tiezheng Yu, Dan Su, Yan Xu, Etsuko Ishii, Ye Jin Bang, Andrea Madotto, and Pascale Fung. 2023. Survey of Hallucination in Natural Language Generation. ACM Computing Surveys 55(12):1-38. https://doi.org/10.1145/3571730.

[38] Potsawee Manakul, Adian Liusie, and Mark J. F. Gales. 2023. SelfCheckGPT: Zero-Resource Black-Box Hallucination Detection for Generative Large Language Models. In Proceedings of the 2023 Conference on Empirical Methods in Natural Language Processing (EMNLP 2023). arXiv:2303.08896.

[39] Sewon Min, Kalpesh Krishna, Xinxi Lyu, Mike Lewis, Wen-tau Yih, Pang Wei Koh, Mohit Iyyer, Luke Zettlemoyer, and Hannaneh Hajishirzi. 2023. FActScore: Fine-grained Atomic Evaluation of Factual Precision in Long Form Text Generation. In Proceedings of the 2023 Conference on Empirical Methods in Natural Language Processing (EMNLP 2023). arXiv:2305.14251.

[40] Sebastian Farquhar, Jannik Kossen, Lorenz Kuhn, and Yarin Gal. 2024. Detecting Hallucinations in Large Language Models Using Semantic Entropy. Nature, 630(8017), 625-630. https://doi.org/10.1038/s41586-024-07421-0.

[41] Jannik Kossen, Jiatong Han, Mrinank Razzak, Lisa Schut, Swami Malik, and Yarin Gal. 2024. Semantic Entropy Probes: Robust and Cheap Hallucination Detection in LLMs. arXiv:2406.15927.

[42] Zechen Bai, Pichao Wang, Tianjun Xiao, Tong He, Zongbo Han, Zheng Zhang, and Mike Zheng Shou. 2024. Hallucination of Multimodal Large Language Models: A Survey. arXiv:2404.18930.

[43] Amos Azaria and Tom M. Mitchell. 2023. The Internal State of an LLM Knows When It's Lying. In Findings of the Association for Computational Linguistics: EMNLP 2023. arXiv:2304.13734.

[44] Linus Malmqvist. 2024. Sycophancy in Large Language Models: Causes and Mitigations. arXiv:2411.15287.

[45] Albert Gu and Tri Dao. 2024. Mamba: Linear-Time Sequence Modeling with Selective State Spaces. In Proceedings of the Conference on Language Modeling (COLM 2024, Oral). arXiv:2312.00752.

[46] Iz Beltagy, Matthew E. Peters, and Arman Cohan. 2020. Longformer: The Long-Document Transformer. arXiv:2004.05150. Retrieved from https://arxiv.org/abs/2004.05150.

[47] Luyu Gao, Zhuyun Ma, Kai Shu, and Diyi Yang. 2022. Precise Zero-Shot Dense Retrieval without Relevance Labels (HyDE). arXiv:2212.10496.

[48] Bowen Peng, Jeffrey Quesnelle, Honglu Fan, and Enrico Shippole. 2024. YaRN: Efficient Context Window Extension of Large Language Models. In Proceedings of the International Conference on Learning Representations (ICLR 2024).

[49] Songlin Yang, Bailin Wang, Yikang Shen, Rameswar Panda, and Yoon Kim. 2024. Gated Linear Attention Transformers with Hardware-Efficient Training. arXiv:2312.06635.

[50] Yuhuai Wu, Markus N. Rabe, DeLesley Hutchins, and Christian Szegedy. 2022. Memorizing Transformers. In Proceedings of the International Conference on Learning Representations (ICLR 2022). arXiv:2203.08913.

[51] Shi-Qi Yan, Jia-Chen Gu, Yun Zhu, and Zhen-Hua Ling. 2024. Corrective Retrieval Augmented Generation. arXiv:2401.15884. Retrieved from https://arxiv.org/abs/2401.15884.

[52] Soyeong Jeong, Jinheon Baek, Sukmin Cho, Sung Ju Hwang, and Jong Park. 2024. Adaptive-RAG: Learning to Adapt Retrieval-Augmented Large Language Models through Question Complexity. In Proceedings of the 2024 Conference of the North American Chapter of the Association for Computational Linguistics (NAACL 2024). arXiv:2403.14403.

[53] Darren Edge, Ha Trinh, Nixon Cheng, Joshua Bradley, Alex Chao, Apurva Mody, Steven Truitt, and Jonathan Larson. 2024. From Local to Global: A Graph RAG Approach to Query-Focused Summarization. arXiv:2404.16130.

[54] Zhuowan Li, Cheng Li, Mingyang Zhang, Qiaozhu Mei, and Michael Bendersky. 2024. Retrieval Augmented Generation or Long-Context LLMs? A Comprehensive Study and Hybrid Approach. In Proceedings of the 2024 Conference on Empirical Methods in Natural Language Processing (EMNLP 2024), Industry Track. arXiv:2407.16833.

[55] Zhiqing Sun, Sheng Shen, Shengcao Cao, Haotian Liu, Chunyuan Li, Yikang Shen, Chuang Gan, Liangyu Gui, Yu-Xiong Wang, Yiming Yang, Kurt Keutzer, and Trevor Darrell. 2024. Aligning Large Multimodal Models with Factually Augmented RLHF. In Findings of the Association for Computational Linguistics: ACL 2024.

[56] Haoxiang Hu, et al. 2024. LRP4RAG: Detecting Hallucinations in Retrieval-Augmented Generation via Layer-wise Relevance Propagation. arXiv:2408.15533.

[57] Jiangjie Song, Xianghui Wang, Jiaqi Zhu, Yuanhao Wu, Xingyi Cheng, Randy Zhong, and Cheng Niu. 2024. RAG-HAT: A Hallucination-Aware Tuning Pipeline for LLM in Retrieval-Augmented Generation. In Proceedings of the 2024 Conference on Empirical Methods in Natural Language Processing (EMNLP 2024), Industry Track.

[58] Aditi Singh, Abul Ehtesham, Saket Kumar, and Shiva Srinath. 2025. Agentic Retrieval-Augmented Generation: A Survey on Agentic RAG. arXiv:2501.09136.

[59] Shahul Es, Jithin James, Luis Espinosa-Anke, and Steven Schockaert. 2024. RAGAs: Automated Evaluation of Retrieval Augmented Generation. In Proceedings of the 18th Conference of the European Chapter of the Association for Computational Linguistics (EACL 2024), System Demonstrations.

[60] Jon Saad-Falcon, Omar Khattab, Christopher Potts, and Matei Zaharia. 2024. ARES: An Automated Evaluation Framework for Retrieval-Augmented Generation Systems. In Proceedings of the 2024 Conference of the North American Chapter of the Association for Computational Linguistics (NAACL 2024). arXiv:2311.09476.

[61] Cheng Niu, Yuanhao Wu, Jiaqi Zhu, Siliang Xu, KaShun Shum, Randy Zhong, Jiangjie Song, and Tao Zhang. 2024. RAGTruth: A Hallucination Corpus for Developing Trustworthy Retrieval-Augmented Language Models. In Proceedings of the 62nd Annual Meeting of the Association for Computational Linguistics (ACL 2024).

[62] Oscar Ayala and Patrick Bechard. 2024. Reducing Hallucination in Structured Outputs via Retrieval-Augmented Generation. In Proceedings of the 2024 Conference of the North American Chapter of the Association for Computational Linguistics (NAACL 2024), Industry Track. arXiv:2404.08189.

[63] Junqing He, et al. 2023. Never Lost in the Middle: Mastering Long-Context Question Answering with Position-Agnostic Decompositional Training. arXiv:2311.09198.

[64] Tri Dao and Albert Gu. 2024. Transformers are SSMs: Generalized Models and Efficient Algorithms Through Structured State Space Duality. In Proceedings of the 41st International Conference on Machine Learning (ICML 2024).

[65] Simran Arora, Sabri Eyuboglu, Michael Zhang, et al. 2024. Simple linear attention language models balance the recall-throughput tradeoff. In Proceedings of the 41st International Conference on Machine Learning (ICML 2024).
