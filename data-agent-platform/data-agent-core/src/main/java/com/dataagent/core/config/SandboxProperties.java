package com.dataagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.util.Set;

/**
 * 代码沙箱安全配置
 * <p>
 * 控制 Docker 沙箱的安全限制和代码审计规则。
 */
@ConfigurationProperties(prefix = "sandbox")
public record SandboxProperties(

        /** 沙箱 Docker 镜像名称 */
        @DefaultValue("data-agent-sandbox:latest") String image,

        /** 内存限制（MB） */
        @DefaultValue("512") int memoryMb,

        /** CPU 核心数限制 */
        @DefaultValue("1.0") double maxCpus,

        /** 执行超时（秒） */
        @DefaultValue("120") int timeoutSeconds,

        /** 是否禁用网络 */
        @DefaultValue("true") boolean networkDisabled,

        /** 只读根文件系统 */
        @DefaultValue("true") boolean readOnlyRoot,

        /** 沙箱预热池大小（减少冷启动延迟） */
        @DefaultValue("3") int warmPoolSize,

        /** 临时文件系统大小（MB） */
        @DefaultValue("256") int tmpfsSizeMb,

        /** 禁止导入的 Python 模块 */
        @DefaultValue({"os","subprocess","socket","requests","urllib","http","ftplib","smtplib","telnetlib","ctypes","multiprocessing","importlib","shutil","pathlib","glob","sys"})
        Set<String> forbiddenImports,

        /** 允许安装的 pip 包白名单 */
        @DefaultValue({"pandas","numpy","scipy","scikit-learn","matplotlib","seaborn","statsmodels","openpyxl"})
        Set<String> allowedPackages,

        /** 禁止在用户代码中调用的函数 */
        @DefaultValue({"os.system","os.popen","os.exec","os.spawn","subprocess.run","subprocess.Popen","eval(","exec(","compile(","__import__(","open(","pickle.","marshal."})
        Set<String> forbiddenCalls
) {}
