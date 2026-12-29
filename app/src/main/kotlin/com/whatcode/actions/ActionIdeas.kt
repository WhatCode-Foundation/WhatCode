package com.whatcode.actions

import com.whatcode.R

/** Making an action from words, and ready-made ones. No Android here (unit tested). */
object ActionIdeas {

    const val SHAPE = "Shape: {\"name\":..,\"triggers\":[{\"type\":..}],\"steps\":[..]}. " +
        "Triggers: phrase{say}, button, time{at:\"HH:mm\",days:\"mon,fri\"}, battery{below|above}, charging{state:on|off}, " +
        "wifi{state:connected|disconnected}, bluetooth{state,name}, notification{app,contains}, app{name}. " +
        "Steps: {do:TOOL,args:{},into:VARIABLE}, {if:C,then:[],elif:[{if:C,then:[]}],else:[]}, {repeat:N,steps:[]}, " +
        "{while:C,steps:[]}, {wait:SECONDS}, {set:NAME,to:VALUE}, {run:ACTION_NAME}, {stop:true}. " +
        "Tools: ask{request}, ai{prompt}, open_app{name}, open_url{url}, notify{text}, speak{text}, copy{text}, tap{text}, " +
        "type{text}, press{button:back|home|recents}, web{url}, termux{command}. " +
        "C is {left,op,right} with op one of = != < <= > >= contains starts ends empty, or {ai:question}, {all:[C]}, {any:[C]}, {not:C}. " +
        "Put {variable} in text to use a value; battery, charging, wifi, time, date and day are always there."

    const val PROMPT = "You write one action for a phone. Reply with the JSON only. " + SHAPE

    /** The object inside an answer that may have words or a code fence around it. */
    fun read(answer: String): Action {
        val from = answer.indexOf('{')
        val to = answer.lastIndexOf('}')
        if (from < 0 || to < from) throw ActionFormat.Invalid("The answer held no action. Try saying it another way.")
        return ActionFormat.parse(answer.substring(from, to + 1))
    }

    val TEMPLATES: List<Pair<Int, String>> = listOf(
        R.string.action_template_battery to """{"name":"Low battery","triggers":[{"type":"battery","below":"20"}],"steps":[{"do":"speak","args":{"text":"Battery is at {level} percent"}}]}""",
        R.string.action_template_morning to """{"name":"Good morning","triggers":[{"type":"time","at":"07:00"}],"steps":[{"do":"notify","args":{"text":"Good morning. It is {day}, {date}."}}]}""",
        R.string.action_template_read to """{"name":"Read messages","triggers":[{"type":"notification","app":"WhatsApp"}],"steps":[{"do":"speak","args":{"text":"{title} says {text}"}}]}""",
    )
}
