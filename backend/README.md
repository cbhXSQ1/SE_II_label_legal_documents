# 后端多模块工程

本目录为法律论证标注与教学支持系统的后端，按契约模块拆分，功能层、数据层和规则层可以并行开发。

## 模块

```text
backend/
├─ legal-common/      公共结果、分页、枚举、异常、密码摘要
├─ legal-data-api/    实体和 Repository 接口
├─ legal-data-mysql/  MySQL Jdbc 实现和迁移脚本
├─ legal-rule-api/    规则接口
├─ legal-rule-impl/   规则实现
├─ legal-function/    功能层服务、DTO、控制器、支撑类和事件
└─ legal-app/         启动类、配置和集成装配
```

## 构建与测试

```bash
mvn -f backend/pom.xml test
```

功能层单独编译：

```bash
mvn -f backend/pom.xml -pl legal-function -am test
```

启动：

```bash
mvn -f backend/pom.xml -pl legal-app -am spring-boot:run
```

数据层集成测试需要设置 `LEGAL_TEST_JDBC_URL`、`LEGAL_TEST_DB_USER`、`LEGAL_TEST_DB_PASSWORD`；未设置时跳过。

## 约定

- 页面接口字段以 `接口文档/后端/功能层/功能层对页面接口.md` 为准。
- 数据层契约以 `接口文档/后端/功能层/对数据层.md` 为准。
- 规则层契约以 `接口文档/后端/功能层/对函数层.md` 为准。
- 功能层只依赖 `legal-common`、`legal-data-api`、`legal-rule-api`，不直接依赖 MySQL 实现和规则实现。
