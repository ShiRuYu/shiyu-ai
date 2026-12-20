-- 复习任务同日唯一索引：(tenant_id, student_id, knowledge_id, review_date)。
-- 仓储判重走 MyBatis-Flex 逻辑删除过滤（del_flag=0），软删行不参与判重，故唯一性只约束未删行：
-- PostgreSQL 生成文件由生成脚本把本语句转成 del_flag=0 的部分唯一索引；H2 不支持部分索引，
-- 以 del_flag 入键近似（同键至多一条未删行、一条软删行）。
-- 本脚本为启动增补，每次启动幂等执行：先清理存量重复再建索引，存量重复不阻断启动。
-- 保留策略：同一键（按 del_flag 分组，保证 H2 五列唯一键可建）内已完成（status=2）优先，
-- 其次保留 id 最小（最早生成）的一条；其余重复行物理删除——它们是并发判重失效产生的重复
-- 生成行，无任何表引用 edu_review_task 主键，且软删会与 H2 含 del_flag 的唯一键冲突，
-- 判重本身也不看软删行，物理删除不改变可见数据。
UPDATE "EDU_REVIEW_TASK" SET "DEL_FLAG" = 0 WHERE "DEL_FLAG" IS NULL;
DELETE FROM "EDU_REVIEW_TASK"
WHERE "ID" IN (
    SELECT "ID" FROM (
        SELECT "ID",
               ROW_NUMBER() OVER (
                   PARTITION BY "TENANT_ID", "STUDENT_ID", "KNOWLEDGE_ID", "REVIEW_DATE", "DEL_FLAG"
                   ORDER BY CASE WHEN "STATUS" = 2 THEN 0 ELSE 1 END, "ID"
               ) AS "RN"
        FROM "EDU_REVIEW_TASK"
    ) "RANKED"
    WHERE "RN" > 1
);
CREATE UNIQUE INDEX IF NOT EXISTS "UK_RT_TENANT_STUDENT_KNOWLEDGE_DATE"
    ON "EDU_REVIEW_TASK"("TENANT_ID", "STUDENT_ID", "KNOWLEDGE_ID", "REVIEW_DATE", "DEL_FLAG");
