// Shizuku UserService 的 Binder 接口：在 shell(UID 2000) 进程里执行一条 sh 命令。
// 由 Shizuku 服务端实例化 UserShellService，App 端 bindUserService 拿到代理后调用。
package com.cjhsy.linkzone.shizuku;

interface IUserShell {
    /**
     * 执行一条非交互 sh 命令。
     *
     * @param command   完整命令（不要前缀 "adb shell"）
     * @param timeoutMs 超时毫秒，到时杀进程
     * @param dir       工作目录；为空或不可写时由服务端兜底
     * @return Bundle：exit_code(int) / stdout(String) / stderr(String) /
     *         timed_out(boolean) / uid(int)
     */
    Bundle execute(String command, long timeoutMs, String dir);
}
