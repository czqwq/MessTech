# OC2 启动介质与自定义磁盘

单机和专用服务器都内置 OpenOS II、Sedna Linux、CP/M 2.2 和两种引导固件。第一次装机可选 OpenOS II。用 RISC-V 处理器分别刻录闪存和小型硬盘，再把处理器、闪存、硬盘和一条 2 MiB 内存装进有电的计算机。开机看到 `/ # ` 后，输入 `ls /bin` 可以查看已安装的程序。

| 客体系统 | 处理器与闪存 | 启动盘 | 终端 |
|---|---|---|---|
| OpenOS II | RISC-V 与 `flash/riscv` | `hdd/openos2`，默认小型硬盘 | `/ #`，运行 `lua` 进入交互环境 |
| CP/M 2.2 | Z80 与 `flash/z80` | `floppy/cpm`，插入总线上的软驱或机器人的软盘槽 | `A>`，运行 `DIR` 查看文件 |
| Sedna Linux | RISC-V 与 `flash/riscv` | `hdd/sedna`，默认大型硬盘，内置 8 MiB 根盘 | 使用 `root` 登录，官方镜像默认密码为空 |

上游 Linux 装机示例使用三条 4 MiB 内存。CP/M 的 Z80 主板自带内存。刻录、修复和擦除方式见[工作台配方](recipes.md)。硬件配置和命令可对照上游 `common/src/main/resources/assets/oc2/doc/en_us/systems/` 下的三份系统手册。

## 使用内置 Linux

用空白大型硬盘与 RISC-V 处理器刻录系统盘，再用空白闪存和同一种处理器写入 Sedna 固件。把系统盘放入第一个硬盘槽。预装 Linux 的机箱默认装有两条 8 MiB 内存。以 `root` 登录后，输入 `uname -sr` 查看内核信息，输入 `poweroff` 正常关机。

模组从 JAR 中按需解压 `assets/oc2/media/sedna.img.gz`。启动、刻录和首次挂载均无需联网。联机时服务端决定可用介质。若 `admin.storage.maxBlobCapacity` 是小于 8 MiB 的正数，内置 Linux 模板将被过滤。已有玩家磁盘不会在升级时重新写入。

旧版的 `config/oc2/media/hdd/sedna.bin` 和 `config/oc2/media/sedna-buildroot-0.2.12.jar` 只能提供与内置盘字节完全相同的镜像。现在仅在 JAR 缺少内置盘资源时才读取这两个路径，优先使用裸盘。旧文件留在原处即可。要定制系统请使用下节的数据包。

以下校验值来自[上游发布包](https://github.com/fnuecke/buildroot/releases/tag/0.2.12)，根盘按解压后的内容计算。

| 文件 | SHA-256 |
|---|---|
| `sedna-buildroot-0.2.12.jar` | `39cbdb3f1b45fe164470d24e7b30c60a611d6ba5abea8982251def92e259cf99` |
| `generated/rootfs.ext2` | `5e6763531fad446f0514ca9462182c214630d1603d747c84d7595ac30da4bf3c` |

## 添加或覆盖介质

1.7.10 在启动时扫描 `config/oc2/data/`，沿用上游 `docs/datapack.md` 中 `data/` 之下的目录结构。把文件解开放置。目录示例如下。

```text
config/oc2/data/
  example/
    block_devices/
      hdd/
        rescue.json
        rescue.bin
    cpm/
      hello.z80
    file_systems/
      programs.json
      programs.zip
```

`rescue.bin` 是原始镜像，`rescue.json` 是同名 UTF-8 描述文件。文件名和命名空间用小写 ASCII 字母、数字、下划线、点和连字符。`name` 和 `color` 都是可选字段。`color` 取英文染料名。缺少描述文件时忽略对应镜像。

```json
{ "name": "Rescue", "color": "cyan" }
```

示例对应物品 NBT 字符串 `oc2Image` 的值 `example:block_devices/hdd/rescue.bin`。`hdd`、`floppy` 和 `flash` 分别对应硬盘、软盘和闪存。自定义镜像受 `admin.storage.maxBlobCapacity` 限制，软盘另受 `vm.sizes.floppySize` 限制，固件最多 8192 字节。描述文件最多 4096 字节，名称最多 128 个 UTF-16 代码单元，完整 ID 最多 256 个字符。自定义介质描述文件与 CP/M 附加文件合计最多 4096 个，超出时忽略这一批自定义介质。具体检查见 [MediaPacks.java](../../src/main/java/li/cil/oc2/media/MediaPacks.java)。

在 `oc2` 命名空间下放置同名的一对文件即可覆盖内置模板。例如 `config/oc2/data/oc2/block_devices/hdd/openos2.json` 与 `openos2.bin` 可替换默认 OpenOS II。五个内置 ID 的短名见首表，完整形式为 `oc2:block_devices/<短名>.bin`。用 `sedna.json` 和 `sedna.bin` 覆盖 Linux 后执行 `/oc2reload media`。移除这两个文件并重载即可恢复内置版本。

**模板只在首次挂载时复制。** 玩家写入的数据由存档中的 [Medium](../../src/main/java/li/cil/oc2/storage/Medium.java) 管理。更新或移除模板不改写已经初始化的介质。要重做系统盘，先备份重要数据，再刻录新盘。联机只同步名称、颜色、标识和容量等元数据，镜像不会通过此通道发给玩家。

### 在线更新模板

把文件在扫描目录外写完，一起放入目标目录，再执行 `/oc2reload media`。移除模板时也要同时移走描述文件和镜像。首次启动会跳过读取失败的可选文件。显式重载时，遇到无效描述文件、缺失镜像、超出容量或 CP/M 文件写入失败，服务器保留上次成功载入的目录。详情见[管理员命令](filesystem.md#管理员命令)。

自定义二进制镜像在介质首次挂载时读取。重载失败保留清单，无法还原管理员已改动或删除的文件。文件大小、修改时间或文件标识与清单不符会中止初始化。修复文件并重载后，取出尚未初始化的介质再重新插入。客户端收齐本次传输的全部分页后才切换显示内容。

### 换盘和排错

外接软驱和闪存驱动器允许带电换盘。请先在客体中完成存盘并停止访问，已挂载的卷应先卸载。手持软盘右键软驱，或手持闪存芯片右键闪存驱动器，即可插入或直接替换介质。生存模式下，手中只有一件新介质时，旧介质直接回到手持槽。空手潜行右键可单独退盘，生存背包已满时请拾取掉落物。创造模式保留手中的新介质，换盘或退盘前需留一个空槽接收旧介质。

若旧介质写入失败，驱动器保留原物品和内存中的改动，手中的新介质也会保留。检查服务器的可用磁盘空间、存档目录权限和文件占用情况，处理后重试。强制卸载时会尝试保存少量改动到 `.pages`，若存储仍不可写，数据仍有丢失风险。

热插时，损坏、被占用、额度不足或缺少模板的介质会留在插槽中，客体看到空驱动器。排除故障后，取出再插入以重试。正在恢复的虚拟机仍需挂载快照对应的原盘。如果保存快照时驱动器已拒绝某张盘，恢复后它也会保持空载。

驱动器 RPC 的 `hasMedia()` 表示实物已插入，`isMounted()` 表示客体可以访问介质。`getMediaError()` 返回空串或最近一次挂载失败的原因。Z80 的 `DRIVE` 功能 1 继续返回插入状态、软驱标志和容量，功能 2 返回一个字节的挂载标志，随后是无终止符的 ASCII 错误代码。

| 错误代码 | 处理 |
|---|---|
| `storage_inconsistent` | 同一盘只能由一个驱动器挂载。先关闭占用它的机器。若物品是过期副本，扳手确认后使用存档中的现有版本 |
| `storage_corrupted`、`missing_firmware` | 先检查模板与存档备份。扳手重置损坏盘会放弃旧文件的引用，并保留合法容量 |
| `storage_full`、`insufficient_memory` | 核对单盘大小、存档配额和虚拟机内存总预算 |
| `io_error` | 检查服务器日志、镜像是否完整，以及存档目录是否可读写 |

### 备份与回收

建议停服后备份整个世界。区块、玩家和物品 NBT 中保存的是引用。回档时要同时恢复同一时刻的 `<世界>/oc2/`，包括以下文件。

| 存档相对路径 | 用途 |
|---|---|
| `oc2/media/<UUID>.oc2` | 可写磁盘、软盘和闪存的主文件 |
| `oc2/media/<UUID>.pages` | 客体已刷盘、等待合并的写入记录。丢弃它可能使已写入的数据消失 |
| `oc2/snapshots/<UUID>.oc2` | 虚拟机快照 |
| `oc2/trash/<UUID>.oc2`、`oc2/media/<UUID>.retired` | 玩家主动擦除或重新刻录后仍可能恢复的旧版本 |

`admin.storage.maxBlobCapacity` 控制每张盘的字节上限。设为 0 时仍受 256 MiB 的实现上限约束。降低上限不会截断已初始化的盘，超过上限的旧盘需要恢复足够的配额才能再次挂载。默认 CP/M 盘需要至少 512 KiB 的 `vm.sizes.floppySize`。

`admin.storage.maxBlobCount` 分别限制每个世界中的介质和快照文件数，设为 0 关闭数量限制。回收目录最多保留 `admin.storage.maxTrashedBlobCount` 份旧盘。设为 0 时，经过验证的主动擦除会直接删除旧文件。回收目录已满且旧盘都处在 `admin.storage.blobEvictionGraceHours` 宽限期内时，新擦除的盘暂存为 `.retired`，继续计入介质额度。额度紧张时才按时间先后回收已过宽限期的旧盘。普通盘即使长时间未挂载也不会因此被删除。实现见 [WorldBlob](../../src/main/java/li/cil/oc2/storage/WorldBlob.java)。

机器人合成模块擦除或重新刻录介质时，先确认原材料已从货舱扣除、最终产物已放入货舱，再根据实际消耗的九格原材料核对旧盘。其他模组修改合成结果、改动货舱或导致产物无法放入时，若合成未能提交，旧盘文件会保留。即使关闭回收目录，这条保护仍然生效。

## 给 Z80 提供 CP/M 文件

`config/oc2/data/<命名空间>/cpm/` 的文件会加入默认 CP/M 软盘。无需 JSON。软盘自带 `ZMAC.COM`、`ZML.COM`、`DEVLIB.INC` 等文件，OC2 还加入 `OCAPI.INC`、`REDSTN.Z80`、`REDWAIT.Z80`、`SERCHAT.Z80`。整盘覆盖 `oc2:block_devices/floppy/cpm.bin` 时使用覆盖盘原样内容。

自定义文件取最后一级文件名，使用可打印 ASCII 的 8.3 格式。纯 ASCII 文本会转为 CRLF 行尾、追加 `1A` 十六进制结束符。二进制保持原样。转换后每个文件最多 16 KiB。内置文件优先，自定义文件按路径字典序先到先得，重名、非法名称或空间不足的文件会记录警告并跳过。实现见 [CpmImage.java](../../src/main/java/li/cil/oc2/media/CpmImage.java)。

## 给 RISC-V 提供只读文件

RISC-V 的 `/mnt/builtin` 是独立的只读 9P 文件系统。`config/oc2/data/<命名空间>/file_systems/` 下的每一层由同名 JSON 和 ZIP 组成。上例的 `programs.json` 可写 `{"order": 100}`。把脚本放在 `programs.zip` 中的 `bin/hello.lua`，挂载后路径为 `/mnt/builtin/bin/hello.lua`。该文件层只供 RISC-V 使用。

更新后执行 `/oc2reload scripts`。文件层顺序、容量限制和生效时间见[只读脚本盘与在线重载](filesystem.md)。

## 来源与分发边界

上游 OC2 1.21.1 的 `gradle/libs.versions.toml` 固定了以下三个版本。随模组发布的五个二进制文件放在 [assets/oc2/media](../../src/main/resources/assets/oc2/media)，使用 GZIP 包装以保留原始字节。打包时保留 [META-INF/oc2/media](../../src/main/resources/META-INF/oc2/media) 下的许可和声明。

| 来源 | 取用内容 | 分发依据 |
|---|---|---|
| [oc-openos2 0.1.0](https://fnuecke.github.io/maven/li/cil/oc2/oc-openos2/0.1.0/oc-openos2-0.1.0.jar) | `generated/oc-openos2/disk.img` | 包内 MIT、第三方 NOTICES 和磁盘内 `/usr/share/keymaps/COPYING` |
| [sedna-buildroot 0.2.12](https://github.com/fnuecke/buildroot/tree/0.2.12) | `generated/firmware.bin` 与 `generated/rootfs.ext2` | 引导固件采用 MIT。根盘保留 Linux 内核与各用户程序的独立许可，见 [SEDNA-LINUX-LICENSES.zip](../../src/main/resources/META-INF/oc2/media/SEDNA-LINUX-LICENSES.zip)。 |
| [sedna-cpm 0.4.0](https://github.com/fnuecke/sedna-cpm/tree/0.4.0) | `generated/bootrom.bin`、`generated/cpm.img` | [引导固件和工具 MIT](https://github.com/fnuecke/sedna-cpm/blob/0.4.0/LICENSE)，[CCP 和 BDOS 授权](https://github.com/brouhaha/cpm22/blob/01018abbccce0bdf4874b0b2ed1a048c5fcc2987/LICENSE.txt)，[ED 和 STAT 授权](https://github.com/ivop/cpm22-from-source/blob/1f1767dad466674f267beeb5aa00b9dbe4eaca52/LICENSE)，[ZMAC 和 ZML 授权](https://github.com/fnuecke/sedna-cpm/blob/0.4.0/vendor/hawley/README.md) |
| OC2 1.21.1，`common/src/main/resources/data/oc2/cpm` | 四个 CP/M 示例与头文件 | [OC2 MIT](../../src/main/resources/META-INF/oc2/LICENSE-oc2.txt) |

五份原始镜像的 SHA-256 及在 JAR 中的对应文件见[介质来源清单](../../src/main/resources/META-INF/oc2/media/SOURCES.txt)。[MediaImagesTest](../../src/test/java/li/cil/oc2/media/MediaImagesTest.java) 覆盖内置介质、CP/M 文件内容、自定义镜像、容量检查和登录清单的边界行为。

### 发布 Linux 对应源码

发布含此镜像的模组时，在同一下载位置一起提供 `sedna-buildroot-0.2.12-sources.zip`。玩家只需要安装 MessTech JAR。维护者在仓库根目录执行 `python docs/oc2/linux-sources.py build/oc2-release` 生成源码包。普通 Gradle 构建和游戏运行均不调用该脚本。

[打包脚本](linux-sources.py)按[来源和摘要清单](../../src/main/resources/META-INF/oc2/media/SEDNA-LINUX-SOURCES.txt)下载并校验 Buildroot 源码、内核和目标软件源包。源码包同时包含许可归档和构建指引。上游树包含 `configs/sedna-riscv64_defconfig`、内核与 BusyBox 配置、补丁、根文件系统覆盖目录和安装脚本。TinyCC 使用与构建配置相同提交的源代码快照，打包格式与 Buildroot 的 Git 缓存不同。解包及本地源码覆盖方法见 `SOURCES.txt`。

上游 `board/sedna-riscv64/keymaps.md` 记录了键盘映射名称及生成命令，未标明生成这些文件的 kbd 版本。源码包附带该 Buildroot 树指定的 kbd 2.5.1。上游未承诺根盘构建逐字节可复现。公开发布前需复核键盘映射来源、各组件许可和对应源码完整性。仓库现有标签发布流程不会自动附加这个源码包。
