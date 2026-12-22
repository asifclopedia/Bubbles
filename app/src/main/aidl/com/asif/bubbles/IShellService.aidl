package com.asif.bubbles;

interface IShellService {
    void destroy() = 16777114; // reserved by Shizuku
    String exec(in String[] command) = 1;
}
