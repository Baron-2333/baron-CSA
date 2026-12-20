# B23-CSA

Minecraft Java 26.3 / Fabric 客户端模组：物品分类和仓库存取。`0.1.0-dev.1` 只包含客户端入口，尚无物品或仓库操作功能。

## Windows 离线构建

需要 JDK 25 与现有的官方 Fabric Loader 0.20.1 JAR。Modrinth 已缓存 Loader 时，可以复用，不用下载 Gradle、Minecraft 或 Fabric API。本构建不打包 Loader 或游戏文件。

```powershell
powershell -NoProfile -File .\build.ps1 -Jdk 'C:\path\to\jdk-25' -FabricLoaderJar 'C:\path\to\fabric-loader-0.20.1.jar'
```

产物写入 `build/libs/`。打包会检查模组元数据、JAR 内容和客户端入口；该检查不等于进入游戏测试。

## 首版计划

1. 在独立单人测试世界验证客户端加载，在游戏日志中确认 `[B23-CSA] Client initialized`。
2. 分类绑定多个指定箱子，逐箱开箱扫描；库存查询区分散装、盒内和未读，双箱只记一次。
3. 按绑定存货，跨箱取散装；箱满或不足时报告实际数量。
4. 散装不足时借潜影盒补齐，余料连盒放回原箱；中断时报告盒子最后确认的位置或明确位置未知。

首版不含自动合成、自动打包或投影订单。构建验证通过后才同步源码和版本到 GitHub；JAR 作为版本附件发布，不提交游戏文件、存档、缓存或凭据。
