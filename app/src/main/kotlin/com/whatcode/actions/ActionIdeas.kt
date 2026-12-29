package com.whatcode.actions

import com.whatcode.R

/** Making an action from words, and ready-made ones. No Android here (unit tested). */
object ActionIdeas {

    const val SHAPE = "Shape: {\"name\":..,\"triggers\":[{\"type\":..}],\"steps\":[..]}. " +
        "Triggers: phrase{say}, button, time{at:\"HH:mm\",days:\"mon,fri\"}, battery{below|above}, charging{state:on|off}, " +
        "wifi{state:connected|disconnected}, bluetooth{state,name}, notification{app,contains}, app{name}, " +
        "at{at:\"yyyy-MM-dd HH:mm\"}, sun{event:sunrise|sunset,offset:MINUTES,days,lat,lon}, unlock, boot, " +
        "headphones{state:connected|disconnected}, location{when:enter|leave,lat,lon,radius:METRES}, call{from}, sms{from,contains}. " +
        "For the place the phone is at now, give lat and lon as here. Add \"once\":true to delete the action after it is set off. " +
        "Steps: {do:TOOL,args:{},into:VARIABLE}, {if:C,then:[],elif:[{if:C,then:[]}],else:[]}, {repeat:N,steps:[]}, " +
        "{while:C,steps:[]}, {wait:SECONDS}, {set:NAME,to:VALUE}, {run:ACTION_NAME,with:{NAME:VALUE},into:VARIABLE}, {stop:true}, " +
        "{calc:NAME,is:\"{n}+1\"} (+ - * / % ^ round floor ceil abs sqrt min max random), " +
        "{each:LIST,as:NAME,steps:[]} (one item a line or a JSON array), {break:true}, {continue:true}, " +
        "{try:[],catch:[],retries:N} ({error} holds what failed), {return:VALUE}. " +
        "Tools: ask{request}, ai{prompt}, open_app{name}, open_url{url}, notify{text}, speak{text}, copy{text}, tap{text}, " +
        "type{text}, press{button:back|home|recents}, web{url}, termux{command}, input{question}, choose{question,options}, " +
        "confirm{question} (yes or no), scroll{direction:up|down}, swipe{direction:up|down|left|right}, long_press{text}, " +
        "volume{level:0-100,stream:media|ring|alarm|notification}, flashlight{state:on|off|toggle}, brightness{level:0-100}, " +
        "file_read{path}, file_write{path,text}, file_append{path,text}, file_delete{path}, file_list{path}, clipboard{}, " +
        "http{url,method,body,type}. " +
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
