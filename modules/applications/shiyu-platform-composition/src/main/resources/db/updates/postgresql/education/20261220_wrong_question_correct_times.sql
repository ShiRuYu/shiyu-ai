-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/business/education/shiyu-education-implementation/src/main/resources/db/updates/education/20261220_wrong_question_correct_times.sql

-- 错题存量一次性修正：correct_times 已统一为连续答对次数口径（上限 2、答错清零），
-- status 由次数推导（达到 2 为 0 已攻克，否则 1 待攻克），与 WrongQuestion 服务归一化一致。
-- 执行时机：随 correctTimes 口径上线后的首次启动执行（本脚本为启动增补，幂等，
-- 之后每次启动无不一致行即无操作，可长期保留）。仅修正未删行（del_flag=0）；
-- 软删行不参与查询，不动其历史值。
-- 修正规则：correct_times 为空或负数按 0、超过 2 截断为 2；status 按修正前次数是否
-- 达到 2 推导（>2 同样视为已攻克），覆盖为空或与次数矛盾的旧 status。
UPDATE "edu_wrong_question"
SET "correct_times" = CASE
        WHEN "correct_times" IS NULL OR "correct_times" < 0 THEN 0
        WHEN "correct_times" > 2 THEN 2
        ELSE "correct_times"
    END,
    "status" = CASE WHEN "correct_times" >= 2 THEN 0 ELSE 1 END
WHERE "del_flag" = 0
  AND ("correct_times" IS NULL
       OR "correct_times" < 0
       OR "correct_times" > 2
       OR "status" IS NULL
       OR ("correct_times" >= 2 AND "status" <> 0)
       OR ("correct_times" < 2 AND "status" <> 1));
