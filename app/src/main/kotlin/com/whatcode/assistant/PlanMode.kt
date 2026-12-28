package com.whatcode.assistant

/** In plan mode nothing can change until the person approves a plan. No Android here (unit tested). */
object PlanMode {

    private val LOOKING = setOf(
        "list_files", "read_file", "search", "glob", "check_code", "web_search", "web_fetch", "job_output",
        "todo_write", Engine.HELP_TOOL, AppTools.SKILL_TOOL, AgentPlan.TOOL,
    )

    const val NOTE = "\nPlan mode is on. Read and search only, then call make_plan. Writing files, running commands and " +
        "other changes are refused until the person approves the plan. Only explore helpers may be started.\n"

    fun allows(call: ToolCall): Boolean =
        call.tool in LOOKING || (call.tool == SubAgent.TOOL && call.arg("kind").trim().lowercase() == "explore")
}
