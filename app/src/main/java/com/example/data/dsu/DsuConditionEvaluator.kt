package com.example.data.dsu

/**
 * Safe declarative ALL/ANY visibility rule evaluator (Supplementary PRD §7).
 *
 * Security invariants:
 * - Zero dynamic scripting, reflection, SQL, or shell evaluation.
 * - Allowlisted context families only (`app`, `feature`, `account`, `tournament`,
 *   `payment`, `team`, `segment`, `device`).
 * - Bounded nesting depth (max 3) and bounded leaf count (max 16).
 * - Deterministic priority sorting + conflict resolution (`highest_priority`,
 *   `deny_wins`, `allow_wins`).
 * - Never grants backend authorization; UI presentation only.
 */
object DsuConditionEvaluator {

    val ALLOWED_FAMILIES = setOf(
        "app", "feature", "account", "tournament", "payment", "team", "segment", "device"
    )

    val ALLOWED_OPERATORS = setOf(
        "eq", "neq", "in", "not_in", "gt", "gte", "lt", "lte", "exists"
    )

    data class EvaluationResult(
        val visibility: DsuVisibilityMode,
        val matchedRuleId: String? = null
    )

    fun isSafeField(field: String): Boolean {
        val trimmed = field.trim().lowercase()
        val parts = trimmed.split('.')
        if (parts.size != 2) return false
        return parts[0] in ALLOWED_FAMILIES && parts[1].matches(Regex("^[a-z0-9_]{1,40}$"))
    }

    fun isValidGroup(group: DsuConditionGroup, depth: Int = 1, leafCounter: IntArray = intArrayOf(0)): Boolean {
        if (depth > DSU_MAX_CONDITION_DEPTH) return false
        val mode = group.matchMode.uppercase()
        if (mode != "ALL" && mode != "ANY") return false
        for (leaf in group.leaves) {
            leafCounter[0] += 1
            if (leafCounter[0] > DSU_MAX_CONDITION_LEAVES) return false
            if (!isSafeField(leaf.field)) return false
            if (leaf.operator.lowercase() !in ALLOWED_OPERATORS) return false
        }
        for (child in group.groups) {
            if (!isValidGroup(child, depth + 1, leafCounter)) return false
        }
        return true
    }

    fun evaluateRulesForElement(
        rules: List<DsuVisibilityRule>,
        baseVisibility: DsuVisibilityMode,
        fallbackVisibility: DsuVisibilityMode,
        context: DsuEvalContext
    ): EvaluationResult {
        if (rules.isEmpty()) return EvaluationResult(baseVisibility)

        val sorted = rules.sortedWith(compareBy<DsuVisibilityRule> { it.priority }.thenBy { it.ruleId })
        val matched = mutableListOf<DsuVisibilityRule>()

        for (rule in sorted) {
            if (!isValidGroup(rule.conditions)) {
                return EvaluationResult(fallbackVisibility, rule.ruleId)
            }
            val result = runCatching { evaluateGroup(rule.conditions, context) }.getOrNull()
                ?: return EvaluationResult(fallbackVisibility, rule.ruleId)
            if (result) {
                matched.add(rule)
            }
        }

        if (matched.isEmpty()) return EvaluationResult(baseVisibility)

        // Apply conflict policy declared by highest-priority matched rule
        val policy = matched.first().conflictPolicy
        return when (policy) {
            DsuConflictPolicy.DENY_WINS -> {
                val deny = matched.firstOrNull { it.outcomeVisibility == DsuVisibilityMode.HIDDEN }
                if (deny != null) EvaluationResult(DsuVisibilityMode.HIDDEN, deny.ruleId)
                else EvaluationResult(DsuVisibilityMode.VISIBLE, matched.first().ruleId)
            }
            DsuConflictPolicy.ALLOW_WINS -> {
                val allow = matched.firstOrNull { it.outcomeVisibility == DsuVisibilityMode.VISIBLE }
                if (allow != null) EvaluationResult(DsuVisibilityMode.VISIBLE, allow.ruleId)
                else EvaluationResult(DsuVisibilityMode.HIDDEN, matched.first().ruleId)
            }
            DsuConflictPolicy.HIGHEST_PRIORITY -> {
                val winner = matched.first()
                EvaluationResult(winner.outcomeVisibility, winner.ruleId)
            }
        }
    }

    fun evaluateGroup(group: DsuConditionGroup, context: DsuEvalContext): Boolean {
        val results = mutableListOf<Boolean>()
        for (leaf in group.leaves) {
            results.add(evaluateLeaf(leaf, context))
        }
        for (child in group.groups) {
            results.add(evaluateGroup(child, context))
        }
        if (results.isEmpty()) return true
        return if (group.matchMode.equals("ANY", ignoreCase = true)) {
            results.any { it }
        } else {
            results.all { it }
        }
    }

    private fun evaluateLeaf(leaf: DsuConditionLeaf, context: DsuEvalContext): Boolean {
        val actual = context.resolveField(leaf.field)
        val op = leaf.operator.trim().lowercase()
        return when (op) {
            "exists" -> !actual.isNullOrBlank()
            "eq" -> actual != null && leaf.expectedValue != null &&
                actual.equals(leaf.expectedValue, ignoreCase = true)
            "neq" -> actual == null || leaf.expectedValue == null ||
                !actual.equals(leaf.expectedValue, ignoreCase = true)
            "in" -> {
                if (actual == null) false
                else if (leaf.field.equals("segment.cohort", ignoreCase = true)) {
                    val actualCohorts = actual.split(',').map { it.trim().lowercase() }.toSet()
                    leaf.expectedValues.any { it.trim().lowercase() in actualCohorts }
                } else {
                    leaf.expectedValues.any { it.equals(actual, ignoreCase = true) }
                }
            }
            "not_in" -> {
                if (actual == null) true
                else if (leaf.field.equals("segment.cohort", ignoreCase = true)) {
                    val actualCohorts = actual.split(',').map { it.trim().lowercase() }.toSet()
                    leaf.expectedValues.none { it.trim().lowercase() in actualCohorts }
                } else {
                    leaf.expectedValues.none { it.equals(actual, ignoreCase = true) }
                }
            }
            "gt", "gte", "lt", "lte" -> {
                val lhs = actual?.toDoubleOrNull() ?: return false
                val rhs = leaf.expectedValue?.toDoubleOrNull() ?: return false
                when (op) {
                    "gt" -> lhs > rhs
                    "gte" -> lhs >= rhs
                    "lt" -> lhs < rhs
                    "lte" -> lhs <= rhs
                    else -> false
                }
            }
            else -> false
        }
    }
}
