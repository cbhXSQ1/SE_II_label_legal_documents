-- 指南内容结构化：要素/关系由纯代码改为“代码 + 中文名 + 分组 + 说明”，
-- 图示规则由换行文本改为节点/连线规则 JSON。
-- 旧版数据库里的 v1.2 是指南种子版本，这里一次性补齐中文名与图示规则；
-- 其他历史版本由数据层兼容读取（缺名称时前端回退内置字典）。

UPDATE guide_version
SET non_proposition_types = JSON_ARRAY(
        JSON_OBJECT('code', 'IS', 'name', '争议焦点', 'group', '非命题',
                    'description', '用来刻画法院对案件争议的概括表达，并非一方的主张或意见。'),
        JSON_OBJECT('code', 'AS', 'name', '态度声明', 'group', '非命题',
                    'description', '法院对相关主张态度的表达。'),
        JSON_OBJECT('code', 'SS', 'name', '总结性陈述', 'group', '非命题',
                    'description', '法院最后对整体说理的总结。'),
        JSON_OBJECT('code', 'JG', 'name', '判决依据', 'group', '非命题',
                    'description', '在总结性陈述后法院作出判决的依据。'),
        JSON_OBJECT('code', 'JD', 'name', '判决结果', 'group', '非命题',
                    'description', '法院最终做出的裁判决定。'),
        JSON_OBJECT('code', 'Non-O', 'name', '其他非论证成分', 'group', '非命题',
                    'description', '不能归类到前述非论证成分的类型。')
    ),
    proposition_types = JSON_ARRAY(
        JSON_OBJECT('code', 'SF', 'name', '个别事实判断', 'group', '事实',
                    'description', '关于案件中个别对象的事实判断，正确性依赖于具体的个案事实。'),
        JSON_OBJECT('code', 'GF', 'name', '一般事实判断', 'group', '事实',
                    'description', '为规范适用提供经验或背景支撑，具有类案的可重复适用性。'),
        JSON_OBJECT('code', 'SM', 'name', '个别规范判断', 'group', '个别规范',
                    'description', '具体相关主体做出的具有法律意义的评价判断。'),
        JSON_OBJECT('code', 'SM-C', 'name', '合同及合同解释', 'group', '个别规范',
                    'description', '来源于合同条款或对合同条款的规范性解释。'),
        JSON_OBJECT('code', 'GM', 'name', '一般规范判断', 'group', '一般规范',
                    'description', '构成法律论证的规范基础，是连接个案事实与裁判结论的核心要素。'),
        JSON_OBJECT('code', 'GM-L', 'name', '法律条文', 'group', '一般规范',
                    'description', '对权威性规范性文件内容的直接引用或完全转述。'),
        JSON_OBJECT('code', 'GM-I', 'name', '法律解释', 'group', '一般规范',
                    'description', '对法律条文含义、适用范围或适用条件所作的解释性判断。'),
        JSON_OBJECT('code', 'GM-U', 'name', '习惯与行业惯例', 'group', '一般规范',
                    'description', '来源于社会习惯、交易习惯或行业通行规则的规范性判断。'),
        JSON_OBJECT('code', 'GM-M', 'name', '道德与价值观念', 'group', '一般规范',
                    'description', '基于价值判断、公序良俗或基本原则作出的规范性判断。'),
        JSON_OBJECT('code', 'GM-O', 'name', '其他规范判断', 'group', '一般规范',
                    'description', '无法稳定归入其他类型的一般规范判断。')
    ),
    relation_types = JSON_ARRAY(
        JSON_OBJECT('code', 'S', 'name', '支持关系', 'lineStyle', 'solid', 'arrow', TRUE,
                    'color', '#303133', 'formal', 'S(pi, pj)',
                    'description', '任意两个命题之间的有序对，前者支持后者。'),
        JSON_OBJECT('code', 'A', 'name', '反对关系', 'lineStyle', 'solid', 'arrow', TRUE,
                    'color', '#303133', 'formal', 'A(po, pc)',
                    'description', '任意两个命题之间的有序对，前者反对后者。'),
        JSON_OBJECT('code', 'J', 'name', '组合关系', 'lineStyle', 'solid', 'arrow', FALSE,
                    'color', '#409eff', 'formal', 'J(p1, p2, …, pn)',
                    'description', '多个命题之间的合取结构。'),
        JSON_OBJECT('code', 'M', 'name', '匹配关系', 'lineStyle', 'solid', 'arrow', TRUE,
                    'color', '#409eff', 'formal', 'M(ps, pg)',
                    'description', '个别判断与一般判断之间的有序对。'),
        JSON_OBJECT('code', 'I', 'name', '同一关系', 'lineStyle', 'solid', 'arrow', FALSE,
                    'color', '#606266', 'formal', 'I(p1, p2, …, pn)',
                    'description', '多个命题语义等同。')
    ),
    diagram_rules = '{"nodes":{"SF":{"shape":"rect","fill":"light","color":"#409eff","label":"个别事实判断"},"GF":{"shape":"rect","fill":"light","color":"#409eff","label":"一般事实判断"},"SM":{"shape":"rect","fill":"light","color":"#409eff","label":"个别规范判断"},"SM-C":{"shape":"rect","fill":"light","color":"#409eff","label":"合同及合同解释"},"GM":{"shape":"rect","fill":"light","color":"#409eff","label":"一般规范判断"},"GM-L":{"shape":"rect","fill":"light","color":"#409eff","label":"法律条文"},"GM-I":{"shape":"rect","fill":"light","color":"#409eff","label":"法律解释"},"GM-U":{"shape":"rect","fill":"light","color":"#409eff","label":"习惯与行业惯例"},"GM-M":{"shape":"rect","fill":"light","color":"#409eff","label":"道德与价值观念"},"GM-O":{"shape":"rect","fill":"light","color":"#409eff","label":"其他规范判断"}},"edges":{"S":{"lineStyle":"solid","arrow":true,"color":"#303133","nodeShape":"circle","nodeFill":"solid","label":"支持关系"},"A":{"lineStyle":"solid","arrow":true,"color":"#303133","nodeShape":"circle","nodeFill":"hollow","label":"反对关系"},"J":{"lineStyle":"solid","arrow":false,"color":"#409eff","nodeShape":"circle","nodeFill":"plus","label":"组合关系"},"M":{"lineStyle":"solid","arrow":true,"color":"#409eff","nodeShape":"circle","nodeFill":"plus","label":"匹配关系"},"I":{"lineStyle":"solid","arrow":false,"color":"#606266","nodeShape":"square","nodeFill":"slash","label":"同一关系"}},"legend":["实心圆：支持关系节点，箭头指向被支持命题","空心圆：反对关系节点，箭头指向被反对命题","“+”圆：组合或匹配关系节点","“/”矩形：同一关系"]}'
WHERE version = 'v1.2'
  AND JSON_TYPE(JSON_EXTRACT(non_proposition_types, '$[0]')) = 'STRING';
