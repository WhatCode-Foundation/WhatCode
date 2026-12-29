package com.whatcode.setup

import com.whatcode.tools.Tool

/** The pages of first-time setup, in order. No Android here (unit tested). */
enum class Step { WELCOME, PURPOSE, TOOLS, THEME, TOOL_SETUP, PERMISSIONS, START, DONE }

/** The sets of tools offered on the second page. */
enum class Preset(val tools: Set<Tool>) {
    CODE(setOf(Tool.EDITOR)),
    FILES(setOf(Tool.EXPLORER)),
    IDE(setOf(Tool.EDITOR, Tool.EXPLORER, Tool.TERMINAL, Tool.GIT, Tool.AGENT, Tool.PLUGINS)),
    DEVELOPER(
        setOf(
            Tool.EDITOR, Tool.EXPLORER, Tool.TERMINAL, Tool.GIT, Tool.AGENT, Tool.PLUGINS,
            Tool.API, Tool.SQL, Tool.DATABASE, Tool.REMOTE, Tool.CI,
        ),
    ),
    EVERYTHING(Tool.values().toSet()),
}

/** The permissions asked during setup. Those of a single feature are asked when it is used. */
enum class Need { ALL_FILES, TERMUX_COMMANDS, NOTIFICATIONS, EXACT_ALARMS, MICROPHONE }

object SetupFlow {

    /** What the chosen tools need. [termux] is true when the terminal uses Termux. */
    fun needs(on: Set<Tool>, termux: Boolean): List<Need> = Need.values().filter {
        when (it) {
            Need.ALL_FILES -> Tool.EXPLORER in on || Tool.EDITOR in on
            Need.TERMUX_COMMANDS -> Tool.TERMUX in on || (termux && Tool.TERMINAL in on)
            Need.NOTIFICATIONS -> Tool.TERMINAL in on || Tool.ASSISTANT in on
            Need.EXACT_ALARMS -> Tool.ASSISTANT in on
            Need.MICROPHONE -> Tool.AGENT in on || Tool.ASSISTANT in on
        }
    }

    /** The pages that apply; those with nothing on them are left out. */
    fun steps(on: Set<Tool>, needs: List<Need>): List<Step> = Step.values().filter {
        when (it) {
            Step.TOOL_SETUP -> setOf(Tool.TERMINAL, Tool.AGENT, Tool.ASSISTANT, Tool.GIT).any(on::contains)
            Step.PERMISSIONS -> needs.isNotEmpty()
            else -> true
        }
    }

    /** The page [by] pages from [from]. A page that stopped applying gives way to the next one that does. */
    fun move(steps: List<Step>, from: Step, by: Int): Step {
        val at = steps.indexOfFirst { it >= from }.coerceAtLeast(0)
        return steps[(at + by).coerceIn(0, steps.lastIndex)]
    }
}
