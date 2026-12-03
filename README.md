# 教学考试系统

基于 Vue 3、Spring Boot 2.7 和 Java 11 的教学考试系统，支持管理员、教师和学生。包含题库与知识点、手动和随机组卷、在线答题、监考、自动收卷、人工阅卷、成绩和知识点分析。

## 目录

- `exam-server/`：Spring Boot 后端、数据库初始化脚本及测试。
- `exam-web/`：Vue 前端及测试。
- `sql/`：数据库结构与历史迁移脚本；升级已有数据库前应先备份并在隔离环境验证。
- `docker/`：前后端镜像构建文件。
- `deploy/kubernetes/modules.example.json`：七个模块 Deployment 与路由的参考清单，默认 0 副本。
- `scripts/fetch_ip_region.py`：下载并校验离线 IP 地区库。

## 本地构建

需要 Python 3.8+、JDK 11、Maven 3.9 和 Node.js 18+。首次构建前下载项目所用的上游离线 IP 地区库，脚本会验证固定版本的 SHA-256 和大小：

```bash
python scripts/fetch_ip_region.py
cd exam-server
mvn -B verify
cd ../exam-web
npm ci
npm test
npm run build
```

运行后端前需设置 `EXAM_JWT_SECRET`（至少 32 字节）和 `EXAM_BOOTSTRAP_ADMIN_PASSWORD`（新库初始化管理员口令，至少 10 字符）。可用 `h2` 配置进行本地开发；使用 MySQL 时设置 `SPRING_PROFILES_ACTIVE=mysql` 以及 `MYSQL_HOST`、`MYSQL_PORT`、`MYSQL_DATABASE`、`MYSQL_USER`、`MYSQL_PASSWORD`。默认生产配置不要启用演示数据或开放注册。前端开发命令为 `npm run dev`。

后端启动 `java -jar exam-server/target/exam-server-2.0.0.jar`；前端生产环境需要将 `/api/` 代理到后端。部署文件位于 `docker/`，构建前同样需要先下载 IP 地区库。生产数据库连接、密钥、HTTPS 入口与存储应根据环境配置，不要将真实凭据或用户数据提交到仓库。

## 模块与部署

系统按前端、用户、题库、试卷、考试、阅卷和管理划分。当前后端为共享数据库的单体应用，可按接口路由部署为多个实例，但各实例运行相同代码；`EXAM_SCHEDULER_ENABLED=false` 可关闭实例中的收卷和切屏定时任务。使用多实例时应仅由一个考试实例启用这些任务。数据库、持久卷、镜像仓库和入口须按部署环境配置。

Kubernetes 参考清单使用 `xxhf-prod` 命名空间，容器限制为 1 CPU、1Gi，题库共享文件卷申请 50Gi。使用前需创建命名空间、构建并替换镜像地址、提供数据库及应用 Secret、恢复或初始化数据库，并配置 HTTPS 入口。此示例使用共享文件卷：多节点运行时须配置支持多节点共享的存储和合适的访问模式，或者将使用该卷的工作负载安排到同一节点。检查路由、数据库安全与容量后再启动并完成端到端验证。

## 数据与许可

项目在 [teaching-exam-platform](https://github.com/EvaXieYi/teaching-exam-platform) 的基础上进行了改造。仓库不包含现场业务数据、备份、密钥、运行日志和镜像包。离线 IP 地区数据由 [ip2region](https://github.com/lionsoul2014/ip2region) 提供，其许可证见 `exam-server/src/main/resources/ip-region/LICENSE.md`。
