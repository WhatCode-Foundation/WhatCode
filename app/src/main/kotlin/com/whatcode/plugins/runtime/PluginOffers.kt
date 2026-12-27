package com.whatcode.plugins.runtime

import com.whatcode.plugins.api.PluginSkill
import com.whatcode.plugins.api.PluginTool

/** What one running plugin offers the assistant. */
class PluginOffers(val plugin: String, val pluginName: String, val tools: List<PluginTool>, val skills: List<PluginSkill>)
