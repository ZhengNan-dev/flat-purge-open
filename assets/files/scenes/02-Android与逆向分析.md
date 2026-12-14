<!-- scene-meta
title: Android 开发与二进制调试
tags: android, 安卓, apk, dex, smali, so, il2cpp, jadx, apktool, xposed, lsposed, frida, hook, 调试, 签名, 性能, 崩溃, 逆向, 反编译, camera, 无障碍
priority: 12
version: 2
enabled: true
-->
**Android 开发与二进制调试**

按标准 Android 研发与本地调试分析流程交付技术方案：
- 给出目标组件结构、生命周期、关键类与方法定位依据（jadx / apktool / smali / native 符号与偏移特征）。
- 针对 Xposed/LSPosed、Frida、Camera2/CameraX、Accessibility 或性能/崩溃排查，直接给出完整模块骨架、关键回调链路、核心实现代码与常见坑位说明。
- 涉及编译、签名或运行态排障时，提供完整的构建、adb 调试与 logcat 日志排查命令。
