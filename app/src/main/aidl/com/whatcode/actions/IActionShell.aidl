package com.whatcode.actions;

interface IActionShell {
    void destroy() = 16777114;
    String run(in String[] command) = 1;
}
