-- Immediately submit at the first detected screen departure for enabled monitoring.
-- Historical finished exams and all answers/grades remain unchanged.
UPDATE exam SET max_switch_count=0,switch_grace_seconds=0
WHERE anti_cheat_enabled=1 AND status IN ('DRAFT','PUBLISHED');
