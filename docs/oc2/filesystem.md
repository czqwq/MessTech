# OC2 的只读脚本盘与在线重载

RISC-V 主板通过 VirtIO 9P 提供名为 `builtin` 的只读文件系统。OpenOS II 和 Sedna Linux 可在 `/mnt/builtin` 读取同一套脚本。单机使用当前实例的配置目录，联机使用服务器的配置目录。Z80 的 CP/M 文件随软盘提供，安装方式见[启动介质与自定义磁盘](media.md)。

## 添加一份脚本包

在服务器上创建两个同名文件。描述文件用 UTF-8 保存。ZIP 根目录直接放要挂载的内容。

```text
config/oc2/data/
  example/
    file_systems/
      programs.json
      programs.zip
        bin/hello.lua
        docs/说明.txt
```

`programs.json` 可使用以下内容。

```json
{ "order": 100 }
```

完整写入两个文件后，管理员执行 `/oc2reload scripts`。等到成功提示后，新建或冷启动一台 RISC-V 计算机，在客体中运行 `cat /mnt/builtin/bin/hello.lua` 检查内容。ZIP 内多包一层 `programs/` 会使客体路径也多出这一层。需要修改脚本时，将它复制到可写磁盘再编辑。

Sedna Linux 的 `/proc/mounts` 可能显示 `rw`。这是客体的挂载选项。宿主的 9P 文件系统仍会拒绝创建、写入、截断、重命名和删除文件。

描述文件也可放在 `file_systems/` 的子目录里。每一层的标识由命名空间和相对路径组成，省略 `.json`。上例的标识为 `example/programs`。内置层为 `oc2/scripts`，顺序值为 0。外部层省略 `order` 时同样取 0。加载器按以下规则合并内容。

1. 先加载 `order` 较小的层。值相同时按层标识的字典序加载。外部层标识和顺序值都与内置层相同时，外部层后加载。
2. 后加载的文件覆盖同路径文件或整个同名目录。两个目录合并。后加载的目录也可取代同名文件。
3. 一个 ZIP 内部的同路径文件重复、文件和目录重名都会导致整层读取失败。仅有 ZIP 没有描述文件时不会加载这层。删除一层时请同时移走两个文件。

## 管理员命令

两条命令都要求权限等级 4，拒绝模拟玩家。服务器控制台输入时省略开头的斜线。一次只能重载一项。后台线程读取文件，服务器在刻末应用结果。切换世界或停服会取消尚未应用的请求。

| 命令 | 更新内容 | 生效范围 |
|---|---|---|
| `/oc2reload scripts` | 内置和外部只读脚本层 | 下一次创建 RISC-V 主板时挂载新文件树。已挂载的主板继续使用原文件树，包括已打开的文件 |
| `/oc2reload media` | 启动介质、外部镜像模板和 CP/M 附加文件 | 刷新服务器模板与在线玩家的介质清单。已经初始化的磁盘数据保持原样 |

启动时，个别脚本包读取失败会记录警告并跳过该包。显式执行 `/oc2reload scripts` 时，如果扫描失败、描述文件无效、同名 ZIP 缺失或不完整，服务器保留上次成功载入的整棵文件树。请在服务器日志中查找 `oc2/FileSystems` 和 `oc2/Reload`，修正指出的文件后重试。更新较大文件时，先在扫描目录外写完，再放入目标目录。

每块主板有独立的 9P 文件编号表，只有不可变的文件树可由多个主板共享。存档快照按路径和打开模式恢复句柄，不保存脚本包的文件内容。主板从快照重建时使用当时已加载的文件树。若原路径已被移除，恢复后的读取可能返回文件不存在。修改正在执行的程序前，建议先正常关机，更新后再开机。

## 目录和容量限制

| 项目 | 限制 |
|---|---|
| 扫描范围 | `file_systems/` 下最多 16 层。命名空间和遍历到的目录项总计最多 8192 项 |
| 描述文件 | 外部最多 64 份，每份最多 4 KiB |
| ZIP | 外部压缩包合计最多 32 MiB，解压后合计最多 16 MiB，单文件最多 4 MiB |
| 条目 | 合计最多 4096 项，包含隐式创建的父目录 |
| ZIP 内路径 | 最多 32 段，整条路径最多 1024 个 UTF-16 代码单元，每段最多 255 个 UTF-8 字节 |

内置脚本和外部脚本分开计算预算。外部层共享一份预算，读取失败时已消耗的容量仍计入本次扫描。支持中文文件名。路径使用正斜线分隔，允许开头的 `./`，禁止绝对路径、空段、内部的 `.`、`..`、反斜线、冒号和空字符。请使用普通目录和文件，避免符号链接。

加载、合并、命令和协议实现分别见 [BuiltinFileSystem](../../src/main/java/li/cil/oc2/fs/BuiltinFileSystem.java)、[LayerReader](../../src/main/java/li/cil/oc2/fs/LayerReader.java)、[ReadOnlyFileSystem](../../src/main/java/li/cil/oc2/fs/ReadOnlyFileSystem.java)、[ReloadCommand](../../src/main/java/li/cil/oc2/fs/ReloadCommand.java) 和 [P9Server](../../src/main/java/li/cil/sedna/p9/P9Server.java)。对应测试见 [BuiltinFileSystemTest](../../src/test/java/li/cil/oc2/fs/BuiltinFileSystemTest.java) 与 [BuiltinProtocolTest](../../src/test/java/li/cil/oc2/fs/BuiltinProtocolTest.java)。
