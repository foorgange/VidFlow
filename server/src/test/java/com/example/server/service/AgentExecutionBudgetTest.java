package com.example.server.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentExecutionBudgetTest {

    @Test
    void rejectsWorkAfterDeadline() throws Exception {
        try (AgentExecutionBudget.Scope ignored = AgentExecutionBudget.open(1)) {
            Thread.sleep(5);
            assertThrows(
                    AgentExecutionBudget.DeadlineExceededException.class,
                    AgentExecutionBudget::remainingMillis);
        }
        assertDoesNotThrow(AgentExecutionBudget::remainingMillis);
    }

    @Test
    void propagatesBudgetStopThroughWrappedErrors() {
        AgentLoopService.BudgetExceededException exhausted =
                new AgentLoopService.BudgetExceededException("预算耗尽");
        IllegalStateException wrapped = new IllegalStateException("model failed", exhausted);
        assertSame(exhausted, assertThrows(
                AgentLoopService.BudgetExceededException.class,
                () -> AgentExecutionBudget.propagateCancellation(wrapped)));
    }

    @Test
    void propagatesDeadlineThroughWrappedErrors() throws Exception {
        try (AgentExecutionBudget.Scope ignored = AgentExecutionBudget.open(1)) {
            Thread.sleep(5);
            IllegalStateException wrapped = new IllegalStateException(
                    "model failed", new RuntimeException("timeout"));
            assertThrows(
                    AgentExecutionBudget.DeadlineExceededException.class,
                    () -> AgentExecutionBudget.propagateCancellation(wrapped));
        }
    }
}
