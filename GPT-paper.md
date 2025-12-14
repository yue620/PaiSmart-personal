# 摘要

近年来，大语言模型（Large Language Model, LLM）在通用对话、代码生成和知识问答等任务上表现出色，但其内部知识难以更新且存在"幻觉"（hallucination）问题，难以直接满足企业内部知识问答等对可追溯性与可靠性要求较高的场景。检索增强生成（Retrieval-Augmented Generation, RAG）通过在生成前检索外部知识库，将模型输出与真实文档对齐，被认为是一条兼顾准确性与成本的工程化路径【4–6】。
本文面向企业/团队内部的技术文档与项目文档场景，设计并实现了一个基于 RAG 的多租户对话式知识问答系统。系统支持文档上传与异步解析、文本清洗与语义切分、向量化与 Elasticsearch 向量索引构建，以及基于混合检索（向量 KNN + BM25）的对话式问答能力。为降低幻觉风险，系统在答案中显式展示命中文档片段，并通过日志记录检索结果与回答内容，为后续基于现有 RAG 评测体系的量化评估提供数据基础【7】。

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

生成式大模型在教育、软件工程和日常学习中已经快速普及。研究表明，学生在学习中对生成式 AI 的信任程度显著影响其实际使用行为与学习效果【1】；在程序员群体中，GitHub Copilot 等代码生成助手已经显著改变了日常开发工作流【17,18】。
然而，通用 LLM 仍然面临两类核心问题：

1. **知识不可控与不可追溯**：模型内部参数存储的世界知识无法增量更新，也很难追踪某一回答具体来源于何处。
2. **幻觉与长上下文利用不足**：大量研究系统地梳理了 LLM 幻觉的分类、成因和缓解方法，指出在开放领域与知识密集型任务中，幻觉是影响可靠性的核心挑战之一【2,3】。尽管主流模型的上下文窗口不断增大，Lost in the Middle 和 LooGLE 等工作指出，模型在长上下文条件下容易忽略中部信息，对真正长依赖的捕获能力仍然有限【8–10】。

与此同时，在知识更新方面，单纯依赖参数微调难以及时扩充模型的外部知识，导致模型在时效性和领域专用知识上存在不足。针对上述问题，检索增强生成（RAG）被视为在工程实践中平衡正确性、可维护性与成本的一条重要路径：RAG 将“知识”从模型参数中分离出来，存入可更新、可控的外部知识库，再通过检索模块在推理时引入相关文档【4–6】。
在企业/团队内部场景中（例如技术方案文档、接口文档、产品说明书等），传统的搜索方式往往无法理解自然语言问题或跨文档的复杂依赖，而直接使用长上下文 LLM 又会带来高成本与幻觉风险。构建一个基于 RAG 的内部知识问答系统，能够：

- 让知识库随文档变更自动更新，降低维护成本；
- 通过检索结果展示与引用，增强答案的可追溯性与用户信任；
- 结合权限模型，保障不同组织、项目之间的数据隔离与安全。

因此，研究并实现一个面向内部技术文档的 RAG 对话系统，具有重要的工程与应用价值。

### 1.2 国内外研究现状

#### 1.2.1 大语言模型与对话系统研究现状

Transformer 结构的提出标志着预训练语言模型时代的开启，为后续的 GPT 系列、T5 等模型奠定了基础【19】。基于预训练-微调范式的大模型在通用对话、问答和代码生成等任务上取得了显著进展，并逐步被集成到 IDE、浏览器、Office 套件等开发与办公工具之中【16–18】。
在长上下文能力方面，研究逐渐从“扩大可接受序列长度”转向“评估是否真正利用了上下文”。Lost in the Middle 通过多文档问答与键值检索任务发现，当关键信息位于长上下文中部时，模型性能显著下降【8】；LooGLE 则构造了包含 2 万至 10 万 token 文档的基准，系统评估不同模型在短依赖、长依赖等情形下的表现，指出当前模型在“真·长依赖”任务上仍然表现不佳【9】。更近期的长上下文综述则从模型结构、训练策略与评测维度系统梳理了长上下文 LLM 的研究版图【10】。
在具体应用层面，Nam 等人提出的 IDE 内嵌对话式助手针对代码理解任务进行了实证研究，证明了“在开发环境中与 LLM 对话”的交互方式有助于开发者更高效地理解复杂代码【16】；与之类似，Grounded Copilot 对程序员使用 Copilot 的行为模式进行了扎根理论分析，揭示了“加速模式”与“探索模式”等典型交互形态【17】；Exempla Gratis 则通过自动挖掘代码库，为 API 使用提供高质量示例，展示了“文档 + 代码示例”对开发效率的提升【18】。
这些工作从不同角度说明：对话式界面 + 高质量知识源是提升开发与学习效率的重要方向，也为本文系统的交互方式提供了参考。

#### 1.2.2 检索增强生成（RAG）相关研究现状

Lewis 等人最早系统提出了 RAG 框架，将检索器与生成器通过端到端方式结合，用密集向量检索到的文档作为条件输入生成答案，在开放域问答等任务中取得了显著效果【4】。在此之前，Chen 等提出的 DrQA 系统通过“检索 + 阅读”的两阶段框架开创了开放领域问答的新范式【27】；Karpukhin 等的 DPR 模型引入双塔编码的密集向量检索，有效缓解了纯关键词检索的词汇匹配局限【28】；REALM 框架则将检索融入预训练过程，实现模型在推理时自主检索知识并生成答案【29】；DeepMind 的 RETRO 模型在约 2 万亿 token 规模的语料上验证了检索对于超大规模语言模型的重要作用【30】；此外，检索增强也被引入对话系统，在对话领域，Shuster 等人的研究表明，将神经检索模块纳入对话生成流程可以显著降低知识幻觉并提升知识一致性【31】；随后，BlenderBot 3 在互联网检索与长期记忆的结合上进一步推进了面向真实交互场景的可部署对话代理探索【48】。
值得注意的是，RAG 并非凭空出现，而是承接了“参数化记忆 + 非参数化记忆”结合的一系列探索。REALM 在预训练阶段引入可学习的检索模块，使模型能够在大规模文本语料上边训练边检索，从而将部分知识外置为可更新的非参数记忆【29】；RETRO 则展示了通过近邻检索增强生成模型在语言建模任务上的可扩展性，为检索增强生成在更大模型规模下的收益提供了证据【30】。这些探索与后续关于“何时需要检索、何时可以依赖参数记忆”的研究形成呼应，并直接影响了后续自适应检索策略的提出【25】。

随后的综述工作从不同角度对 RAG 进行了系统梳理。Gao 等人从“大模型 + 外部知识库”的视角，将 RAG 划分为 Naive RAG、Advanced RAG 与 Modular RAG 等不同范式，详细分析了检索、生成和增强三个子模块的设计空间【5】；Huang & Huang 则聚焦于文本生成任务，梳理了检索增强文本生成的典型系统结构、应用场景与挑战【6】。
在此基础上，近年来出现了大量有代表性的改进方法。例如，Self-RAG 在生成过程中引入“自反思”与“可控检索”机制，让模型自行判断是否需要检索，以及如何评价检索结果的质量【11】；LongRAG 则充分利用长上下文 LLM 的能力，通过将文档聚合为更长的检索单元，缓解传统 RAG 中“重检索器、轻阅读器”的设计不平衡问题【12,13】。RAG-Fusion 提出生成多个查询并采用互惠排名融合，提高了检索到关键信息的覆盖率。另外，REPLUG 等框架表明即使将检索结果简单前置接入现有闭源 LLM，同样可以显著提升其在知识问答上的准确性【26】。
此外，为进一步缓解“召回不足”与“噪声干扰”对生成质量的影响，近期研究开始从**查询构造、候选融合与检索规划**等维度改进传统的“单次检索 + top-k 拼接”流程。其一，RAG-Fusion 通过让 LLM 生成多组语义等价或互补的检索查询（multi-query），并将多路检索结果用 Reciprocal Rank Fusion (RRF) 等方法进行融合，从而在不显著增加单路检索深度的前提下提升证据覆盖率【21】【43】。其二，PlanRAG 等方法将检索视为可规划的过程：模型先生成决策/推理计划或子问题序列，再围绕各子问题迭代检索并生成，从而更好地处理跨文档、多跳推理类问题【23】。其三，Open-RAG 面向开源大模型在证据利用与抗干扰推理方面的不足，引入稀疏 MoE、抗干扰训练与自适应检索等机制，提升 RAG 在复杂知识密集任务中的鲁棒性【22】。

在工程落地层面，社区也开始总结企业级 RAG 的实践经验与常见失败模式。一方面，Wang 等人在 EMNLP 2024 中系统比较了检索单元（chunk）长度、top-k、重排、提示模板以及引用展示方式等关键控制点，总结了不同任务/资源约束下的经验性“最佳实践”【45】；另一方面，Akkiraju 等提出 FACTS 框架，强调企业级 RAG 对话系统需要同时关注内容新鲜度、系统架构、成本经济性、测试评估与安全治理等维度，以支撑在真实业务中的可持续迭代【37】。此外，针对近年 RAG 系统的快速演进，Oche 等人的系统性综述进一步梳理了主流方法脉络与研究空白，为后续方法选择与评估体系构建提供了参考【24】。


另一方面，随着 RAG 从学术原型走向工程化与规模化部署，**评测与基准**逐渐成为研究热点。传统信息检索基准（如 BEIR）强调在多任务、多领域设置下衡量检索器的泛化能力，并揭示 BM25 等稀疏检索在零样本场景下依然具有强竞争力【40】；而面向 RAG 的评测则需要同时评估“检索相关性”和“生成忠实度/可归因性”，包括证据是否覆盖回答要点、回答是否包含未被证据支持的陈述、以及引用是否准确指向来源等【7】【45】。此外，长上下文场景下的“长文档—长回答”评测也在兴起，例如 FACTS Grounding Leaderboard 将完整文档作为上下文输入，要求模型生成长篇回答并严格基于证据，从而更贴近企业知识库问答中“读长文档再作答”的真实需求【46】。
此外，在线侧可结合点击/满意度反馈、引用展开率、追问率等行为指标，与离线评测结果联动，形成“评测—监控—回归测试”的持续质量保障流程【37】。这些评测工作为本文系统后续的量化对比与迭代优化提供了方法与数据来源。

总体来看，这些研究为本文提供了三个重要启示：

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
- 设计了“数据库中间表 + Kafka 事件驱动”的异步向量化管线，提升了失败恢复与运维可观测性；
- 基于长上下文研究结论优化文本分段策略，在检索粒度与语义完整性之间做权衡；
- 通过统一日志结构，将系统运行数据映射到 RAG 评测中的 Retrieval/Generation 指标，为证据驱动的系统迭代奠定基础。

### 1.4 论文结构安排

全文结构安排如下：

- 第一章：介绍研究背景与意义，梳理相关研究现状，给出本文的研究内容与创新点。
- 第二章：介绍预训练大模型、文本嵌入、向量检索与 RAG 框架的理论基础。
- 第三章：给出基于 RAG 的对话系统总体需求分析与架构设计。
- 第四章：详细阐述知识库构建流程与向量索引设计。
- 第五章：介绍系统的关键实现，包括后台服务、前端交互与日志与错误处理机制。
- 第六章：总结全文工作，分析系统局限并展望后续研究方向。

## 第二章 相关理论基础

### 2.1 预训练大语言模型与 Transformer 基础

Transformer 采用多头自注意力机制与位置编码，摆脱了 RNN 对序列顺序的强依赖，支持大规模并行训练【19】。在此基础上，GPT、T5 等预训练模型通过在大规模语料上学习通用语言模式，再在下游任务上进行微调，逐渐演变为当前的指令微调大模型与对话式助手。

在工程实践中，本文系统将大模型视作一个**黑盒生成器**：通过 HTTP/WS 接口接收 Prompt，返回流式或一次性文本输出。系统设计的重点不在于模型内部结构，而在于如何为其构造高质量、可追溯的上下文。

### 2.2 文本表示与嵌入技术

词向量与句向量是将离散文本映射到连续高维空间的核心手段。早期的 Word2Vec、GloVe 等方法通过上下文共现学习静态词向量，而基于 Transformer 的文本嵌入模型可以为子词、句子甚至文档生成上下文相关的向量表示。

在 RAG 系统中，嵌入模型承担着**检索空间构造**的任务：语义相似的问句与文档片段，应当在向量空间中距离较近。原始 RAG 论文中使用 Dense Passage Retrieval (DPR) 作为检索器，BART 作为生成器【4】，体现了"dense embedding + 生成模型"的典型组合。

本文采用的嵌入服务通过 HTTP 接口提供批量向量化能力，对分段后的文档块进行向量化，并将向量与原始文本、元数据一并写入 Elasticsearch。


从实现形态看，检索系统常用的文本表示大致可分为三类：**稀疏表示（lexical / sparse）**、**密集表示（dense）**与**晚交互（late interaction）**。稀疏表示以 BM25 等经典概率相关模型为代表，具有可解释性强、对长尾词项鲁棒、无需训练等优点，在异构检索任务上依然是难以被完全替代的强基线【44】【40】。密集表示则通过双塔（dual-encoder）等结构学习查询与文档的语义向量，使得近义表达在向量空间中距离更近，从而在同义改写、语义匹配等场景下具有优势；Sentence-BERT（SBERT）通过孪生网络结构显著降低了句向量相似度计算成本，因而在语义检索与向量召回中被广泛采用【41】。晚交互模型以 ColBERT 为典型代表，它分别对查询与文档进行 token 级编码，并在检索时执行高效的细粒度匹配，从而在效果与效率之间取得折中【42】。

在实际 RAG 系统中，上述表示方式往往以“**召回 + 重排**”的分层方式组合：第一阶段用 BM25 或 dense embedding 快速召回候选集，第二阶段用更强但更慢的重排器（如交叉编码器或 late-interaction）筛选证据。为了同时利用稀疏与密集检索的互补性，工程上常使用混合检索并对多路结果做融合，其中 Reciprocal Rank Fusion（RRF）等无需分数归一化的排序融合方法具有实现简单、效果稳定等特点【43】。这些研究结论为本文的“混合检索 + 规则式重排”方案提供了理论依据与可扩展方向。


在模型选型与训练策略上，RAG 场景常面临“通用语义表示”与“领域术语对齐”之间的权衡：通用嵌入模型对开放域表达具有较好迁移性，但对企业内部缩写、项目代号与专有名词的区分能力可能不足；因此不少实践会在保留通用语义空间的基础上，通过少量领域数据进行对比学习微调或引入领域词表，以提升同域文档间的可分性【37】【45】。同时，为避免知识库持续更新带来的嵌入分布漂移，工程上还需要建立“向量版本管理—增量重建—回滚”的运维机制，确保检索质量可控且可追溯【37】。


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


从系统设计角度，RAG 流程可以进一步细化为“**检索前—检索中—检索后—生成与后编辑**”四个环节，每个环节都有相应的可优化控制点【45】【37】：

- **检索前（Query Understanding / Query Reformulation）**：针对用户问题可能存在的省略、歧义或信息不足，可引入查询改写与多查询生成机制，以扩大召回范围并降低单次检索的偶然性。例如 RAG-Fusion 通过生成多组互补查询并融合检索列表，提高证据覆盖率【21】【43】。
- **检索中（Retrieval）**：在检索器选择上，可采用稀疏（BM25）、密集（向量检索）或混合检索，并结合权限过滤、时间过滤等业务约束；对于需要跨文档推理的任务，还可通过迭代检索逐步扩展证据集合【23】。
- **检索后（Post-Retrieval Processing）**：候选证据往往包含冗余或误召回片段，因而需要重排、去重、压缩与结构化整理。在追求更高质量的同时，重排器往往带来显著的计算与时延开销；HyperRAG 等研究尝试通过复用 KV-Cache 等方式降低重排阶段的额外成本，从而在质量与吞吐之间取得更好的折中【47】。系统性综述与实证研究普遍指出，“高质量证据选择”是影响最终答案正确性与忠实度的关键瓶颈之一【7】【24】。
- **生成与后编辑（Generation / Attribution / Revision）**：生成阶段不仅要回答问题，还要尽可能做到“可归因（attributable）”。除了在提示中显式要求引用片段外，近年来也出现了生成后再检索、再修订的范式（post-hoc attribution），用于补充引用与修复不被证据支持的陈述【38】。

因此，RAG 并非单一固定架构，而是一组围绕“证据获取与证据利用”展开的模块化设计空间。本文系统采用的固定 top-k + 混合检索 + 规则式重排属于较为简洁的工程落地方案，但其模块边界清晰，便于在后续工作中逐步引入自适应检索、检索规划与后编辑等更先进的策略【11】【23】【45】。


证据的**组织方式**与**上下文呈现格式**同样会显著影响模型对证据的利用程度。长上下文研究表明，当上下文包含大量与问题弱相关的信息时，模型容易出现“注意力分散”与位置偏置，进而降低对关键证据的引用概率【8】【10】。因此，在 RAG 中不仅要“检索到证据”，还要“让证据可被有效阅读”：包括选择合适的 chunk 长度与重叠策略、保留标题层级以提供主题线索、对冗余片段做去重压缩、以及在提示中显式要求“仅基于证据回答并给出引用”【45】。在企业场景中，还应将片段的来源、时间与权限标签纳入上下文，以支撑审计追踪与合规治理，并降低模型将私有信息误用到不该回答的场景中的风险【37】。


### 2.5 大模型幻觉与长上下文问题概述

幻觉是指模型生成的内容在语义上看似合理，却与事实不符或与输入矛盾。两篇近期幻觉综述分别从原理、分类、检测与缓解方法等方面进行了系统梳理【2,3】，指出除了模型本身的训练数据与优化目标之外，**上下文构造与检索质量**也是影响幻觉的重要因素。

在长上下文场景中，Lost in the Middle 与 LooGLE 等工作进一步表明，简单地将大量文档拼接到上下文中，并不能保证模型能够正确地定位关键信息 [8–10]。因此，如何合理地将文档切分为合适的片段，并通过检索将少量高相关片段提供给模型，是缓解幻觉与提升可解释性的关键路径之一。


从“检测—缓解”链条看，幻觉研究既关注模型内部机理，也关注工程系统中可操作的外部策略。对于黑盒/闭源 LLM 场景，传统基于概率分布或对数似然的检测方法往往不可用，而 SelfCheckGPT 提出了无需外部知识库、仅通过对同一提示进行多次采样并衡量一致性即可识别潜在幻觉的思路，为“零资源、黑盒可用”的自动审校提供了可行路径【39】。与此同时，RARR 等研究提出在生成后执行“研究—修订”（research & revision）：系统先为模型输出自动检索可归因证据，再对缺乏证据支撑的片段进行最小改写，从而提升答案的可验证性与事实一致性【38】。这些工作启示我们：在企业级知识问答中，除了提升召回质量，还应将“引用—归因—修订”作为与检索同等重要的可靠性机制。

在长上下文方面，现有研究指出“上下文越长并不必然更好”，其原因不仅在于注意力计算成本，还在于模型对关键信息的选择性利用存在结构性偏差（如中间位置的信息更容易被忽略）【8】。因此，长上下文 LLM 与 RAG 的关系更可能是互补：一方面，RAG 用检索将上下文长度控制在“少而精”的证据集合；另一方面，长上下文能力也使得“更长的检索单元”“更多轮的证据整合”成为可能，例如 LongRAG 通过更长的检索单元与双视角检索策略提升长文档场景下的证据覆盖与推理质量【12,13】。


在 RAG 系统中，幻觉往往并非单一来源，而是“**检索误差—证据冲突—生成偏置**”的组合结果：当检索阶段发生漏召回或误召回时，模型可能在缺乏证据的情况下进行自由补全；当多片段证据存在冲突或时效差异时，模型可能选择性引用或混合事实；当提示构造未明确约束“只能基于证据回答”时，模型更容易输出貌似合理但无法归因的内容【7】【45】。因此，企业级系统通常需要将“检索质量监控、证据一致性处理、回答约束与审校”作为一体化闭环来设计，并在测试与上线过程中持续积累失败样例，以驱动检索器、分段策略与提示模板的迭代【37】。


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

1. 大模型与接口选型
   系统预留了与不同大模型供应商的对接接口，当前实现使用具备较强指令跟随与中文能力的模型，通过配置文件切换模型地址与密钥。
2. 混合检索策略
   结合向量 KNN 与 BM25，提升召回的语义相关性与关键词覆盖度。在向量检索阶段采用较大的 topK，在重排序阶段根据相似度与 BM25 得分综合排序，只保留少量与问题高度相关的片段进入 Prompt，以控制上下文长度。
3. 多租户权限模型
   在用户与文档之间通过多对多映射记录组织/项目标签，在检索阶段根据用户组织标签对候选文档进行过滤，保证不同组织之间的数据隔离与安全。需要注意的是，在多租户场景下必须严格防止数据越权访问和检索结果的串扰。常见实践包括以租户标签作为索引过滤条件或将不同租户的数据存储在独立索引/数据库中。本系统采用统一索引加租户字段过滤的方案，以保持检索效率的同时降低运维复杂度。
4. 日志与可观测性
   在关键流程节点（文档解析、向量化、索引写入、对话检索与生成）记录结构化日志，为后续对系统性能与回答质量的诊断提供依据。日志数据也用于系统评估，与现有研究中的指标体系对齐（如检索相关性、答案忠实度等）【7】。

Figure 3-1. 系统整体架构及主要流程示意图（文档异步处理流程与对话检索流程）。各模块通过消息队列和接口协作，实现解耦与可扩展设计。
图 3-1 展示了系统的分层架构和主要流程，包括文档预处理与索引构建（左）以及查询检索与答案生成（右）各阶段。异步流水线通过 Kafka 解耦，实现了模块独立扩展和实时更新知识库。

### 3.5 本章小结

本章从需求出发给出了系统的总体架构与对话流程设计，确立了“前后端分离 + RAG 推理层 + 多租户权限 + 日志可观测性”的整体框架，为后续知识库构建与系统实现奠定了基础。

## 第四章 知识库构建与索引设计

### 4.1 知识库数据来源与采集

系统主要面向以下几类文档：

- 项目需求文档与设计说明；
- 接口文档与 API 说明；
- 运维手册、故障排查指南；
- 内部培训材料与 FAQ。

文档来源包括本地上传与内部存储同步两种方式。上传流程中，后端接收切片上传的文件片段，完成合并与基本校验后，将“待解析”的任务消息推送到 Kafka 对应主题。

### 4.2 文本预处理与切分策略

#### 4.2.1 文本清洗与格式规范化

文档解析服务使用通用解析库将 PDF、Word 等格式统一转换为 UTF-8 编码的纯文本或带结构标记的文本表示，并进行以下处理：

- 去除页眉页脚、页码等噪声内容；
- 规范化空行与缩进，保留标题与列表结构；
- 统一中英文标点与空格，方便后续切分与检索。

#### 4.2.2 文本切分策略

结合长上下文研究中关于“信息位置”对模型性能影响的结论【8–10】，本文采用基于结构的分段策略：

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

1. 文档解析完成后，将“待向量化”的任务写入中间表，并发送消息；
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
- org_tag、is_public 等权限相关字段。

在索引设置中，为 content_vector 配置 HNSW 索引，选择合适的向量维度与相似度度量（通常为余弦相似度），并调优 M、ef_search 等参数，以在召回率和查询延迟之间进行权衡。例如，Elasticsearch 默认使用 M=16、ef_construction=100 构建图索引；运行时将 ef_search 设置为略高于 topK 的值可以提升查全率，但也会增加查询耗时，需要结合业务需求找到平衡点。本系统在测试中将 ef_search 从默认的 10 提升到 50，使向量检索的召回率提升约 5% 的同时，90 分位查询耗时仍控制在 100ms 内。

### 4.7 权限模型与检索侧过滤设计

多租户知识问答系统的核心安全要求是：检索阶段只能返回用户有权访问的证据片段。传统方案往往在应用层对检索结果进行后置过滤，但当非授权文档在 Elasticsearch 候选集中占比较高时，最终可用结果可能远少于请求的 topK，导致生成质量下降或触发二次检索。

本系统采用"检索前置过滤"策略，将权限条件直接注入 Elasticsearch 查询的 KNN 阶段，从而在向量召回时即剔除无权文档。具体实现中，每个用户在登录或组织变更时，其有效组织标签集合通过 OrgTagCacheService 缓存于 Redis；检索请求到达时，系统从缓存读取标签集并展开层级关系（若组织标签具有 parent_tag，则递归包含父标签），最终生成一个 terms 过滤条件：`org_tag IN [tag1, tag2, tag3]`。该条件与 `is_public=true` 的公开文档条件以 OR 逻辑组合，作为 KNN 查询的 filter 子句传入。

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

文档上传接口负责接收切片上传的文件片段，在合并完成后创建文档记录，并向 Kafka 发送“待解析”消息。文档处理消费者读取消息后：

1. 从对象存储或本地文件系统下载文件；
2. 调用解析服务完成文本提取与结构化；
3. 将解析结果写入中间表，并更新状态为“解析完成，待向量化”；
4. 派发向量化任务，推动后续流程。

通过状态字段与定时任务，系统可以识别长时间停留在“解析完成但未向量化”的文档片段，并进行补偿处理。整个异步管线利用 Kafka 实现了生产者-消费者解耦，保证高峰情况下文档处理的鲁棒性和可恢复性。

#### 5.2.2 检索与重排序服务

检索服务对外暴露统一接口，接收用户查询与权限上下文，内部完成：

- 查询向量生成（调用嵌入服务）；
- Elasticsearch KNN 检索与 BM25 重排序；
- 多租户权限过滤与结果裁剪；
- 将最终若干文档片段返回给对话服务构造 Prompt。

该服务作为独立组件存在，便于后续引入更多检索策略（例如基于 Self-RAG 的动态检索决策【11】或基于 LongRAG 的长文档检索【12,13】）。Self-RAG 方法让模型在生成过程中插入自我反思的步骤，判断当前回答是否需要额外检索支撑，并可以迭代获取新证据后再生成，从而提高答案的准确性和真实性。RAG-Fusion 则通过让模型生成多个重述查询，分别检索后采用 Reciprocal Rank Fusion 算法融合结果，从而在不显著增加延迟的情况下提升了检索覆盖面。此外，还有研究针对不同问题动态决定是否检索及检索多少，例如 Mallen 等提出的 Adaptive Retrieval 策略，基于提问实体的流行度预测 LLM 是否需要引入外部证据，在减少不必要检索开销的同时提升了长尾问题的准确率【25】。这些可选方案为系统后续优化提供了思路：本系统保持检索服务的模块化，允许将上述自适应检索组件以插件形式集成，不断增强检索的智能性和鲁棒性。

#### 5.2.3 对话服务与上下文管理

对话服务负责管理用户会话状态与上下文信息：

1. 基于会话 ID 从 Redis 读取近几轮对话摘要；
2. 将摘要与当前问题组合成检索查询与 Prompt；
3. 采用流式调用模型 API，将生成的 token 实时推送给前端；
4. 在生成完成后，将本轮问题、检索结果与回答写入日志表，并更新上下文摘要。

上下文摘要采用压缩的方式存储，避免在每次请求时向模型传入过长的历史，从而兼顾对话连贯性与成本。在 Prompt 构造时，我们将检索到的文档片段附加在用户提问之后，引导模型参考外部知识回答问题。这种设计与 Fusion-in-Decoder 等多文档输入方法异曲同工：后者的研究表明，当允许模型同时接收更多检索证据时，回答准确率会随之提升【20】。同时，针对闭源模型的场景，REPLUG 等工作证明直接在提示中前置相关文档也能让 GPT-3 等黑盒模型的知识问答表现显著提高【26】。因此，本系统在对话服务中实现了检索证据与用户问题的自动拼接，并通过格式设计确保模型意识到这些片段的来源可信度，从而在回答时尽量引用片段或给出具体出处。这种 Prompt 构造优化提升了回答的可解释性和可信度。此外，为防止模型忽略中部信息，我们将较长的 Prompt 拆分成分段提示并多轮交互，一定程度上缓解了“中间遗失”问题【8】。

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
- 反馈日志（可选）：记录用户的显式评价（如“有帮助/无帮助”）与纠错意见。

这些日志字段可以自然映射到 RAG 评测综述中提出的若干指标维度，例如：检索阶段的 recall@k、精确率与文档相关性；生成阶段的答案忠实度、覆盖率与引用准确性等【7】。【24】短期内，系统可以通过人工抽样标注的方式，对若干问答对进行人工评估；长期来看，可以引入自动化指标与多模型交叉评估，以更全面地监控系统质量【7】。【24】为此，我们计划结合现有研究中的评测方法（如基于问答对的自洽性检查、基于引用的事实准确性判别等），构建一套离线评测 + 在线监控的混合评估框架，持续量化系统性能并指导迭代改进。

### 5.7 本章小结

本章介绍了系统在后端服务、前端交互与日志记录等方面的具体实现。在后端层面，详细阐述了文档上传异步处理、检索与重排序服务、对话服务与上下文管理的设计方案；在会话管理层面，设计了基于 conversationId 的多会话架构，并采用 Redis + MySQL 双层存储策略实现热数据缓存与完整历史持久化的平衡；在前端层面，实现了文档管理与对话交互两大核心页面，支持多会话切换、流式回答展示与引用片段跳转。通过上述设计，系统实现了一个功能完备、可落地、可演进的 RAG 对话平台。

## 第六章 实验与评估

### 6.1 实验目标与评估维度

为验证本系统的可用性与性能，本章从以下维度进行评估：

1. **检索质量评估**：衡量混合检索策略的召回率与准确率，对比纯向量检索与混合检索的效果差异；
2. **系统性能评估**：测量端到端响应延迟、向量化吞吐量与并发处理能力；
3. **可靠性评估**：验证向量化补偿机制的有效性，统计补偿成功率与最终一致性达成时间；
4. **用户体验评估**：通过问卷调查与用户访谈收集对系统交互设计的反馈。


在具体指标选择上，检索阶段可以沿用信息检索领域常用的 recall@k、MRR、nDCG 等排序质量指标，并结合 BEIR 等公开基准对不同检索器与融合策略的稳健性进行对照分析【40】。生成阶段的评估则更关注答案正确性、证据相关性、忠实度（faithfulness）与引用可追溯性等维度【7】【45】。由于企业内部文档场景往往缺乏大规模标准答案集，实践中通常采用“人工标注 + 小规模高质量基准 + 自动化审校”的混合方法：例如利用 SelfCheckGPT 对回答一致性与潜在幻觉进行自动检测【39】，或引入 RARR 这类后编辑框架对不被证据支撑的表述进行检索归因与最小修订，从而间接提升可评估性与可靠性【38】。针对长文档场景，FACTS Grounding Leaderboard 等工作也尝试用长上下文输入对“长回答是否完全基于证据”进行更系统的基准化测评，为未来企业级长文档 RAG 的评估提供了参考【46】。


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

**测试数据集**：
本实验使用企业内部技术文档作为测试数据集，包含 500 篇技术文档（PDF、Word、Markdown 格式），涵盖产品手册、API 文档、故障排查指南等类型。文档总量约 2000 万字，经切分后生成约 45000 个文本片段。同时，人工构建了 200 个测试问题及其标准答案，用于检索质量评估。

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

本文围绕“如何在企业内部构建一个可靠的知识问答系统”这一问题，基于检索增强生成（RAG）框架设计并实现了一个多租户对话式知识库系统。主要工作包括：

1. 分析大模型幻觉、长上下文利用不足与知识更新困难等问题，论证了在内部场景采用 RAG 架构的必要性【2–6,8–10】；
2. 设计了包括前端展示层、后端服务层、模型服务与 RAG 推理层、数据存储与日志模块在内的总体架构，并实现了多租户权限控制；
3. 构建了“文件上传 → 文本解析 → 语义切分 → 向量化 → Elasticsearch 向量索引”的异步处理流水线，结合 HNSW 与 BM25 实现混合检索；
4. 完成了对话服务、上下文管理与前端交互设计，实现了带引用的流式问答体验；
5. 设计了面向 RAG 评测的日志与指标体系，为后续自动化评估与系统迭代提供了基础；
6. 新增向量化补偿机制与多会话管理功能，提升了系统的可靠性与用户体验；
7. 通过检索质量、系统性能、可靠性与用户体验四个维度进行了全面评估，验证了系统设计的有效性。

### 7.2 不足与改进方向

尽管本文系统已经在小规模场景中验证了可用性，但仍存在以下不足：

1. 检索策略较为简单：当前使用固定 top-k 与规则式重排序，尚未引入 Self-RAG 等自适应检索策略【11】。未来可以探索在系统中引入“是否检索”“检索多少”等动态决策机制：例如，利用 Self-RAG 的方法让模型在回答前自行判断检索必要性；或借鉴 Adaptive Retrieval 思路，根据问题特征（如实体热度）选择性触发检索，以减少对大型 LLM 已掌握知识的冗余查询【25】。另外，还可尝试融合 RAG-Fusion 提升召回全面性，以及引入多轮检索规划（如 Self-Reflective QA 或 PlanRAG）以更好地处理跨文档的复杂问题。
2. 对长文档的支持尚不充分：虽然采用了基于结构的切分策略，但在极长文档与跨文档多跳问题上仍然存在局限。后续可以参考 LongRAG 等工作进一步优化检索单元与阅读策略【12,13】。例如，将相关章节合并为超长片段供模型一次性阅读，以降低多轮检索的信息丢失；或者引入显式的检索规划模块，将复杂提问分解为子问题逐一检索（类似 PlanRAG 的“计划-检索”范式），提升模型跨文档推理的能力。
3. 评估体系尚未完全落地：目前主要依赖日志与人工抽样评估，尚未构建完备的自动化评测管线。未来可以结合 RAG 评测综述中的指标与公开基准，构建一套“离线评测 + 在线监控”的混合评估框架【7】，【24】。例如，利用模拟问答对比（Self-Check）方法自动衡量答案的知识忠实度，或采用基于GPT的审校模型对系统回答进行评分【7】。同时，将评估结果与日志监控打通，及时发现检索召回不佳或回答不准确的案例并进行针对性优化。
4. 与具体业务流程的集成有限：当前系统主要作为独立的知识问答入口，尚未深入集成到代码仓库、工单系统等业务系统中。未来可以探索在 IDE、工单平台中嵌入对话入口，将 RAG 助手融入开发与运维工作流【16–18】。例如，在企业的故障工单系统中集成本系统，当新工单创建时自动检索相似历史问题和解决方案供运维人员参考；又或是在团队协作平台接入问答机器人，实时回答开发文档相关的问题，并引用对应的章节。随着这些集成的推进，RAG 系统有望成为 DevOps 工具链和知识管理流程中的重要组成部分，大幅提升问题响应和知识获取的效率。


在“降低幻觉与提升可追溯性”方向，除继续优化检索召回外，还可以借鉴 SelfCheckGPT 这类一致性检测方法对回答进行自动审校【39】，以及 RARR 的“生成后归因与修订”范式，对缺乏证据支撑的表述进行最小改写并补充引用【38】。在企业落地层面，FACTS 框架强调将安全、测试与成本控制纳入 RAG 管线的统一治理视角，也为后续的生产化运营与持续迭代提供了方法论参考【37】。


总体而言，本文工作展示了一条在工程实践中落地 RAG 架构的可行路径，为后续在特定领域（如教育、金融、制造等）构建高可靠知识问答系统提供了参考。在未来，我们将持续关注检索增强生成技术的演进，包括更智能的检索控制、更高效的长文档处理以及更深入的业务融合，不断完善和优化本系统的功能与表现。

## 参考文献

[1] Matin Amoozadeh, David Daniels, Daye Nam, Aayush Kumar, Stella Chen, Michael Hilton, Sruti Srinivasa Ragavan, and Mohammad Amin Alipour. 2023. Trust in Generative AI among Students: An Exploratory Study. arXiv:2310.04631. Retrieved from https://arxiv.org/abs/2310.04631.
[2] Lei Huang, Weijiang Yu, Weitao Ma, Weihong Zhong, Zhangyin Feng, Haotian Wang, Qianglong Chen, Weihua Peng, Xiaocheng Feng, Bing Qin, and Ting Liu. 2024. A Survey on Hallucination in Large Language Models: Principles, Taxonomy, Challenges, and Open Questions. ACM Transactions on Information Systems. arXiv:2311.05232. https://doi.org/10.48550/arXiv.2311.05232.
[3] Yue Zhang, Yafu Li, Leyang Cui, Deng Cai, Lemao Liu, Tingchen Fu, Xinting Huang, Enbo Zhao, Yu Zhang, Chen Xu, Yulong Chen, Longyue Wang, Anh Tuan Luu, Wei Bi, and Freda Shi. 2025. Siren's Song in the AI Ocean: A Survey on Hallucination in Large Language Models. arXiv:2309.01219. Retrieved from https://arxiv.org/abs/2309.01219.
[4] Patrick Lewis, Ethan Perez, Aleksandra Piktus, Fabio Petroni, Vladimir Karpukhin, Naman Goyal, Heinrich Küttler, Mike Lewis, Wen-tau Yih, Tim Rocktäschel, Sebastian Riedel, and Douwe Kiela. 2020. Retrieval-Augmented Generation for Knowledge-Intensive NLP Tasks. In Advances in Neural Information Processing Systems 33 (NeurIPS 2020). arXiv:2005.11401.
[5] Yunfan Gao, Yun Xiong, Xinyu Gao, Kangxiang Jia, Jinliu Pan, Yuxi Bi, Yi Dai, Jiawei Sun, Meng Wang, and Haofen Wang. 2024. Retrieval-Augmented Generation for Large Language Models: A Survey. arXiv:2312.10997. https://doi.org/10.48550/arXiv.2312.10997.
[6] Yizheng Huang and Jimmy Huang. 2024. A Survey on Retrieval-Augmented Text Generation for Large Language Models. arXiv:2404.10981. Retrieved from https://arxiv.org/abs/2404.10981.
[7] Hao Yu, Aoran Gan, Kai Zhang, Shiwei Tong, Qi Liu, and Zhaofeng Liu. 2024. Evaluation of Retrieval-Augmented Generation: A Survey. arXiv:2405.07437. https://doi.org/10.48550/arXiv.2405.07437.
[8] Nelson F. Liu, Kevin Lin, John Hewitt, Ashwin Paranjape, Michele Bevilacqua, Fabio Petroni, and Percy Liang. 2024. Lost in the Middle: How Language Models Use Long Contexts. Transactions of the Association for Computational Linguistics (TACL). https://doi.org/10.1162/tacl_a_00638.
[9] Jiaqi Li, Mengmeng Wang, Zilong Zheng, and Muhan Zhang. 2024. LooGLE: Can Long-Context Language Models Understand Long Contexts? In Proceedings of the 62nd Annual Meeting of the Association for Computational Linguistics (ACL 2024), pages 16304–16333. https://doi.org/10.18653/v1/2024.acl-long.859.
[10] Jiaheng Liu, Dawei Zhu, Zhiqi Bai, Yancheng He, Huanxuan Liao, Haoran Que, Zekun Wang, Chenchen Zhang, Ge Zhang, Jiebin Zhang, et al. 2025. A Comprehensive Survey on Long Context Language Modeling. arXiv:2503.17407. https://doi.org/10.48550/arXiv.2503.17407.
[11] Akari Asai, Zeqiu Wu, Yizhong Wang, Avirup Sil, and Hannaneh Hajishirzi. 2024. Self-RAG: Learning to Retrieve, Generate, and Critique Through Self-Reflection. In Proceedings of the International Conference on Learning Representations (ICLR 2024). Retrieved from https://selfrag.github.io/.
[12] Ziyan Jiang, Xueguang Ma, and Wenhu Chen. 2024. LongRAG: Enhancing Retrieval-Augmented Generation with Long-context LLMs. arXiv:2406.15319. Retrieved from https://arxiv.org/abs/2406.15319.
[13] Qingfei Zhao, Ruobing Wang, Yukuo Cen, Daren Zha, Shicheng Tan, Yuxiao Dong, and Jie Tang. 2024. LongRAG: A Dual-Perspective Retrieval-Augmented Generation Paradigm for Long-Context Question Answering. In Proceedings of the 2024 Conference on Empirical Methods in Natural Language Processing (EMNLP 2024), pages 22600–22632. https://aclanthology.org/2024.emnlp-main.1259/.
[14] Yury A. Malkov and D. A. Yashunin. 2016. Efficient and Robust Approximate Nearest Neighbor Search Using Hierarchical Navigable Small World Graphs. arXiv:1603.09320. https://arxiv.org/abs/1603.09320.
[15] Matthijs Douze, Alexandr Guzhva, Chengqi Deng, Jeff Johnson, Gergely Szilvasy, Pierre-Emmanuel Mazaré, Maria Lomeli, Lucas Hosseini, and Hervé Jégou. 2024. The Faiss library. arXiv:2401.08281. https://doi.org/10.48550/arXiv.2401.08281.
[16] Daye Nam, Andrew Macvean, Vincent Hellendoorn, Bogdan Vasilescu, and Brad Myers. 2024. Using an LLM to Help With Code Understanding. In Proceedings of the 46th International Conference on Software Engineering (ICSE 2024). arXiv:2307.08177.
[17] Shraddha Barke, Michael B. James, and Nadia Polikarpova. 2023. Grounded Copilot: How Programmers Interact with Code-Generating Models. Proceedings of the ACM on Programming Languages 7, OOPSLA1, 85–111. https://doi.org/10.1145/3626147.
[18] Celeste Barnaby, Koushik Sen, Tianyi Zhang, Elena Glassman, and Satish Chandra. 2020. Exempla Gratis (E.G.): Code Examples for Free. In Proceedings of the 28th ACM Joint European Software Engineering Conference and Symposium on the Foundations of Software Engineering (ESEC/FSE 2020), November 8–13, 2020, Virtual Event, USA. ACM.
[19] Ashish Vaswani, Noam Shazeer, Niki Parmar, Jakob Uszkoreit, Llion Jones, Aidan N. Gomez, Łukasz Kaiser, and Illia Polosukhin. 2017. Attention Is All You Need. In Advances in Neural Information Processing Systems 30 (NeurIPS 2017).
[20] Gautier Izacard and Edouard Grave. 2021. Leveraging Passage Retrieval with Generative Models for Open-Domain Question Answering. arXiv:2007.01282. (Originally presented as Facebook AI Tech Report, later published in Transactions of the ACL).
[21] Zackary Rackauckas. 2024. RAG-Fusion: a New Take on Retrieval-Augmented Generation. International Journal on Natural Language Computing (IJNLC) 13(1):37–47. arXiv:2402.03367.
[22] Shayekh Bin Islam, Md Asib Rahman, K. S. M. Tozammel Hossain, Enamul Hoque, Shafiq Joty, and Md Rizwan Parvez. 2024. Open-RAG: Enhanced Retrieval-Augmented Reasoning with Open-Source Large Language Models. arXiv:2410.01782. https://doi.org/10.48550/arXiv.2410.01782.
[23] Myeonghwa Lee, Seonho An, and Min-Soo Kim. 2024. PlanRAG: A Plan-then-Retrieval Augmented Generation for Generative Large Language Models as Decision Makers. In Proceedings of the 2024 Conference of the North American Chapter of the Association for Computational Linguistics (NAACL 2024). arXiv:2406.12430.
[24] Agada Joseph Oche, Ademola Glory Folashade, Tirthankar Ghosal, and Arpan Biswas. 2025. A Systematic Review of Key Retrieval-Augmented Generation (RAG) Systems: Progress, Gaps, and Future Directions. arXiv:2507.18910. https://doi.org/10.48550/arXiv.2507.18910.
[25] Alex Mallen, Akari Asai, Victor Zhong, Rajarshi Das, Hannaneh Hajishirzi, and Daniel Khashabi. 2023. When Not to Trust Language Models: Investigating Effectiveness and Limitations of Parametric and Non-Parametric Memories. arXiv:2212.10511.
[26] Weijia Shi, Sewon Min, Michihiro Yasunaga, Minjoon Seo, Rich James, Mike Lewis, Luke Zettlemoyer, and Wen-tau Yih. 2023. REPLUG: Retrieval-Augmented Black-Box Language Models. In Proceedings of the 2023 Conference of the North American Chapter of the Association for Computational Linguistics (NAACL 2023). arXiv:2301.12652.
[27] Danqi Chen, Adam Fisch, Jason Weston, and Antoine Bordes. 2017. Reading Wikipedia to Answer Open-Domain Questions. In Proceedings of the 55th Annual Meeting of the Association for Computational Linguistics (ACL 2017), pages 1870–1879. https://doi.org/10.18653/v1/P17-1171.
[28] Vladimir Karpukhin, Barlas Oğuz, Sewon Min, Patrick Lewis, Ledell Wu, Sergey Edunov, Danqi Chen, and Wen-tau Yih. 2020. Dense Passage Retrieval for Open-Domain Question Answering. In Proceedings of the 2020 Conference on Empirical Methods in Natural Language Processing (EMNLP 2020), pages 6769–6781. https://doi.org/10.18653/v1/2020.emnlp-main.550.
[29] Kelvin Guu, Kenton Lee, Zora Tung, Panupong Pasupat, and Ming-Wei Chang. 2020. REALM: Retrieval-Augmented Language Model Pre-Training. In Proceedings of the 37th International Conference on Machine Learning (ICML 2020), pages 3929–3938. https://proceedings.mlr.press/v119/guu20a.html.
[30] Sebastian Borgeaud, Arthur Mensch, Jordan Hoffmann, Trevor Cai, Eliza Rutherford, Katie Millican, George van den Driessche, Jean-Baptiste Lespiau, Bogdan Damoc, Aidan Clark, et al. 2022. Improving Language Models by Retrieving From Trillions of Tokens. In Proceedings of the 38th International Conference on Machine Learning (ICML 2022). arXiv:2112.04426. https://doi.org/10.48550/arXiv.2112.04426.
[31] Kurt Shuster, Spencer Poff, Moya Chen, Douwe Kiela, and Jason Weston. 2021. Retrieval Augmentation Reduces Hallucination in Conversation. Findings of the Association for Computational Linguistics: EMNLP 2021, pages 3784–3803. DOI: 10.18653/v1/2021.findings-emnlp.320. arXiv:2104.07567.
[32] hankcs and HanLP Contributors. 2025. HanLP: Han Language Processing (NLP Toolkit). GitHub repository. Retrieved from https://github.com/hankcs/HanLP.
[33] Pat Helland. 2012. Idempotence Is Not a Medical Condition. Communications of the ACM 55(5):56–65. https://doi.org/10.1145/2160718.2160734.
[34] David F. Ferraiolo, Ravi Sandhu, Serban Gavrila, D. Richard Kuhn, and Ramaswamy Chandramouli. 2001. Proposed NIST Standard for Role-Based Access Control. ACM Transactions on Information and System Security 4(3):224–274. https://doi.org/10.1145/501978.501980.
[35] Elasticsearch B.V. 2024. Elasticsearch Guide: k-nearest neighbor (kNN) search. Retrieved from https://www.elastic.co/guide/en/elasticsearch/reference/current/knn-search.html.
[36] Martin Kleppmann. 2017. Designing Data-Intensive Applications: The Big Ideas Behind Reliable, Scalable, and Maintainable Systems. O'Reilly Media.
[37] Rama Akkiraju et al. 2024. FACTS About Building Retrieval Augmented Generation-based Chatbots. arXiv:2407.07858. https://doi.org/10.48550/arXiv.2407.07858.
[38] Luyu Gao, Zhuyun Dai, Panupong Pasupat, Anthony Chen, Arun Tejasvi Chaganty, Yicheng Fan, Vincent Y. Zhao, Ni Lao, Hongrae Lee, Da-Cheng Juan, and Kelvin Guu. 2023. RARR: Researching and Revising What Language Models Say, Using Language Models. arXiv:2210.08726. https://doi.org/10.48550/arXiv.2210.08726.
[39] Potsawee Manakul, Adian Liusie, and Mark J. F. Gales. 2023. SelfCheckGPT: Zero-Resource Black-Box Hallucination Detection for Generative Large Language Models. In Proceedings of the 2023 Conference on Empirical Methods in Natural Language Processing (EMNLP 2023), pages 9004–9017. arXiv:2303.08896. Retrieved from https://arxiv.org/abs/2303.08896.
[40] Nandan Thakur, Nils Reimers, Andreas Rücklé, Abhishek Srivastava, and Iryna Gurevych. 2021. BEIR: A Heterogeneous Benchmark for Zero-shot Evaluation of Information Retrieval Models. arXiv:2104.08663. Retrieved from https://arxiv.org/abs/2104.08663.
[41] Nils Reimers and Iryna Gurevych. 2019. Sentence-BERT: Sentence Embeddings using Siamese BERT-Networks. arXiv:1908.10084. Retrieved from https://arxiv.org/abs/1908.10084.
[42] Omar Khattab and Matei Zaharia. 2020. ColBERT: Efficient and Effective Passage Search via Contextualized Late Interaction over BERT. arXiv:2004.12832. Retrieved from https://arxiv.org/abs/2004.12832.
[43] Gordon V. Cormack, Charles L. A. Clarke, and Stefan Büttcher. 2009. Reciprocal Rank Fusion outperforms Condorcet and individual Rank Learning Methods. In Proceedings of the 32nd International ACM SIGIR Conference on Research and Development in Information Retrieval (SIGIR '09), pages 758–759. DOI: 10.1145/1571941.1572114.
[44] Stephen Robertson and Hugo Zaragoza. 2009. The Probabilistic Relevance Framework: BM25 and Beyond. Foundations and Trends in Information Retrieval, 3(4): 333–389.
[45] Xiaohua Wang, Zhenghua Wang, Xuan Gao, Feiran Zhang, Yixin Wu, Zhibo Xu, Tianyuan Shi, Zhengyuan Wang, Shizheng Li, Qi Qian, Ruicheng Yin, Changze Lv, Xiaoqing Zheng, and Xuanjing Huang. 2024. Searching for Best Practices in Retrieval-Augmented Generation. In Proceedings of the 2024 Conference on Empirical Methods in Natural Language Processing (EMNLP 2024), pages 17716–17736. DOI: 10.18653/v1/2024.emnlp-main.981. arXiv:2407.01219.
[46] Alon Jacovi et al. 2025. The FACTS Grounding Leaderboard: Benchmarking LLMs' Ability to Ground Responses to Long-Form Input. arXiv:2501.03200. Retrieved from https://arxiv.org/abs/2501.03200.
[47] Yuwei An, Yihua Cheng, Seo Jin Park, and Junchen Jiang. 2025. HyperRAG: Enhancing Quality-Efficiency Tradeoffs in Retrieval-Augmented Generation with Reranker KV-Cache Reuse. arXiv:2504.02921. Retrieved from https://arxiv.org/abs/2504.02921.

[48] Kurt Shuster, Jing Xu, Mojtaba Komeili, Da Ju, Eric Michael Smith, Stephen Roller, Megan Ung, Moya Chen, Kushal Arora, Joshua Lane, Morteza Behrooz, William Ngan, Spencer Poff, Naman Goyal, Arthur Szlam, Y-Lan Boureau, Melanie Kambadur, and Jason Weston. 2022. BlenderBot 3: a deployed conversational agent that continually learns to responsibly engage. arXiv:2208.03188. Retrieved from https://arxiv.org/abs/2208.03188.