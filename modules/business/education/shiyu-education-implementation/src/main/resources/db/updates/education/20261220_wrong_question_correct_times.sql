-- 错题存量一次性修正：correct_times 已统一为连续答对次数口径（上限 2、答错清零），
-- status 由次数推导（达到 2 为 0 已攻克，否则 1 待攻克），与 WrongQuestion 服务归一化一致。
-- 执行时机：随 correctTimes 口径上线后的首次启动执行（本脚本为启动增补，幂等，
-- 之后每次启动无不一致行即无操作，可长期保留）。仅修正未删行（del_flag=0）；
-- 软删行不参与查询，不动其历史值。
-- 修正规则：correct_times 为空或负数按 0、超过 2 截断为 2；status 按修正前次数是否
-- 达到 2 推导（>2 同样视为已攻克），覆盖为空或与次数矛盾的旧 status。
UPDATE "EDU_WRONG_QUESTION"
SET "CORRECT_TIMES" = CASE
        WHEN "CORRECT_TIMES" IS NULL OR "CORRECT_TIMES" < 0 THEN 0
        WHEN "CORRECT_TIMES" > 2 THEN 2
        ELSE "CORRECT_TIMES"
    END,
    "STATUS" = CASE WHEN "CORRECT_TIMES" >= 2 THEN 0 ELSE 1 END
WHERE "DEL_FLAG" = 0
  AND ("CORRECT_TIMES" IS NULL
       OR "CORRECT_TIMES" < 0
       OR "CORRECT_TIMES" > 2
       OR "STATUS" IS NULL
       OR ("CORRECT_TIMES" >= 2 AND "STATUS" <> 0)
       OR ("CORRECT_TIMES" < 2 AND "STATUS" <> 1));
