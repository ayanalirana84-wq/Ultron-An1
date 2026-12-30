package com.example.shizuku;

interface IUltronShellService {
    void destroy() = 16777114;
    String execCommand(String command) = 1;
    int getUid() = 2;
}
