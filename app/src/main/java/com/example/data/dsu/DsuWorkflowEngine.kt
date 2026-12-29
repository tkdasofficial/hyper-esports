package com.example.data.dsu

/**
 * Declarative workflow graph validator (PRD §11 & Appendix C).
 * Rejects cyclic graphs, unreachable steps, unknown action IDs, missing destinations,
 * and out-of-bounds timeout/retry parameters before any workflow is accepted.
 */
object DsuWorkflowEngine {

    const val MIN_TIMEOUT_MS = 1_000
    const val MAX_TIMEOUT_MS = 30_000
    const val MAX_RETRIES = 5

    data class ValidationResult(
        val valid: Boolean,
        val errors: List<String> = emptyList()
    )

    fun validateWorkflow(
        workflow: DsuWorkflowSpec,
        allowedActionIds: Set<String> = DsuElementRegistry.ALLOWED_ACTION_IDS
    ): ValidationResult {
        val errors = mutableListOf<String>()
        if (workflow.workflowKey.isBlank()) {
            errors.add("workflow_key_blank")
        }
        if (workflow.steps.isEmpty()) {
            errors.add("workflow_has_no_steps")
            return ValidationResult(false, errors)
        }

        val stepMap = mutableMapOf<String, DsuWorkflowStep>()
        for (step in workflow.steps) {
            if (step.stepId.isBlank()) {
                errors.add("step_id_blank")
                continue
            }
            if (stepMap.containsKey(step.stepId)) {
                errors.add("duplicate_step:${step.stepId}")
            }
            stepMap[step.stepId] = step

            if (step.actionId != null && step.actionId !in allowedActionIds) {
                errors.add("unknown_action:${step.actionId}")
            }
            if (step.timeoutMs !in MIN_TIMEOUT_MS..MAX_TIMEOUT_MS) {
                errors.add("timeout_out_of_bounds:${step.stepId}")
            }
            if (step.maxRetries !in 0..MAX_RETRIES) {
                errors.add("retries_out_of_bounds:${step.stepId}")
            }
        }

        val start = stepMap[workflow.startStepId]
        if (start == null) {
            errors.add("missing_start_step:${workflow.startStepId}")
            return ValidationResult(false, errors)
        }

        // Validate destinations & DFS cycle detection
        val visited = mutableSetOf<String>()
        val inStack = mutableSetOf<String>()

        fun dfs(stepId: String) {
            val step = stepMap[stepId] ?: return
            visited.add(stepId)
            inStack.add(stepId)

            for (nextId in step.nextStepIds) {
                if (nextId !in stepMap) {
                    errors.add("missing_destination:$stepId->$nextId")
                    continue
                }
                if (nextId in inStack) {
                    errors.add("cycle_detected:$stepId->$nextId")
                    continue
                }
                if (nextId !in visited) {
                    dfs(nextId)
                }
            }
            inStack.remove(stepId)
        }

        dfs(workflow.startStepId)

        val unreachable = stepMap.keys - visited
        for (stepId in unreachable) {
            errors.add("unreachable_step:$stepId")
        }

        return ValidationResult(errors.isEmpty(), errors)
    }
}
