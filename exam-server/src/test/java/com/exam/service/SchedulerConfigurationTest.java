package com.exam.service;

import com.exam.mapper.ExamEventMapper;
import com.exam.mapper.ExamRecordMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SchedulerConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Dependencies.class);

    @Test void schedulersAreEnabledByDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(ExamTimeoutScheduler.class);
            assertThat(context).hasSingleBean(ScreenAwayScheduler.class);
        });
    }

    @Test void schedulersCanBeDisabledForOtherModules() {
        runner.withPropertyValues("exam.scheduler.enabled=false").run(context -> {
            assertThat(context).doesNotHaveBean(ExamTimeoutScheduler.class);
            assertThat(context).doesNotHaveBean(ScreenAwayScheduler.class);
        });
    }

    @Configuration
    @Import({ExamTimeoutScheduler.class, ScreenAwayScheduler.class})
    static class Dependencies {
        @Bean ExamRecordMapper records() { return mock(ExamRecordMapper.class); }
        @Bean ExamEventMapper events() { return mock(ExamEventMapper.class); }
        @Bean StudentExamService service() { return mock(StudentExamService.class); }
    }
}
