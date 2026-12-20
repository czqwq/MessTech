# OC2 启动介质与自定义磁盘

单机和专用服务器都内置 OpenOS II、CP/M 2.2 和两种引导固件。第一次装机可选 OpenOS II。用 RISC-V 处理器分别刻录闪存和小型硬盘，再把处理器、闪存、硬盘和一条 2 MiB 内存装进有电的计算机。开机看到 `/ # ` 后，输入 `ls /bin` 可以查看已安装的程序。

| 客体系统 | 处理器与闪存 | 启动盘 | 终端 |
|---|---|---|---|
| OpenOS II | RISC-V 与 `flash/riscv` | `hdd/openos2`，默认小型硬盘 | `/ #`，运行 `lua` 进入交互环境 |
| CP/M 2.2 | Z80 与 `flash/z80` | `floppy/cpm`，插入总线上的软驱或机器人的软盘槽 | `A>`，运行 `DIR` 查看文件 |
| Sedna Linux | RISC-V 与 `flash/riscv` | `hdd/sedna`，默认大型硬盘，需安装下文的系统盘 | 使用 `root` 登录，官方镜像默认密码为空 |

上游 Linux 装机示例使用三条 4 MiB 内存。CP/M 的 Z80 主板自带内存。刻录、修复和擦除方式见[工作台配方](recipes.md)。硬件配置和命令可对照上游 `common/src/main/resources/assets/oc2/doc/en_us/systems/` 下的三份系统手册。

## 让服务器提供 Linux

仅运行世界的一端需要安装。单机使用当前实例的配置目录。专用服务器使用服务端的配置目录。模组不会下载外部文件、启动外部进程或加载介质 JAR 内的 Java 类。

1. 从[上游 Maven 仓库下载 sedna-buildroot-0.2.12.jar](https://fnuecke.github.io/maven/li/cil/sedna/sedna-buildroot/0.2.12/sedna-buildroot-0.2.12.jar)。
2. 选一种放置方式。最简单的是新建 `config/oc2/media/`，把原文件直接放到 `config/oc2/media/sedna-buildroot-0.2.12.jar`，保留文件名，勿放入 `mods/`。也可以作为 ZIP 打开，只取 `generated/rootfs.ext2`，另存为 `config/oc2/media/hdd/sedna.bin`。两者同时存在时优先读裸盘。
3. 重新启动服务器或单机实例。模组校验 8 MiB 的根文件系统内容。路径错误、大小不符或校验失败时不提供这份模板。检查日志中的 `oc2-media`。管理员把 `admin.storage.maxBlobCapacity` 设到 8 MiB 以下也会使这份模板不可用。
4. 用大型硬盘与 RISC-V 处理器刻录系统盘。闪存仍刻录内置的 RISC-V 固件。客户端会在连接时接收服务器的介质清单，无需复制服务器的系统盘。

可在实例目录运行以下 PowerShell 命令核对原文件。表中列出上游发布包与解出的裸盘各自的 SHA-256，二者任选其一。

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath 'config/oc2/media/sedna-buildroot-0.2.12.jar'
```

| 文件 | SHA-256 |
|---|---|
| `sedna-buildroot-0.2.12.jar` | `39cbdb3f1b45fe164470d24e7b30c60a611d6ba5abea8982251def92e259cf99` |
| `generated/rootfs.ext2` | `5e6763531fad446f0514ca9462182c214630d1603d747c84d7595ac30da4bf3c` |

上述安装方式只接受指定版本的官方根文件系统。修改过的 Linux 镜像可按下节作为自定义硬盘提供。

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

在 `oc2` 命名空间下放置同名的一对文件即可覆盖内置模板。例如 `config/oc2/data/oc2/block_devices/hdd/openos2.json` 与 `openos2.bin` 可替换默认 OpenOS II。五个内置 ID 的短名见首表，完整形式为 `oc2:block_devices/<短名>.bin`。`oc2:block_devices/hdd/sedna.bin` 覆盖项也能在没有安装官方 Linux 盘时提供模板。

**模板只在首次挂载时复制。** 玩家写入的数据由存档中的 [Medium](../../src/main/java/li/cil/oc2/storage/Medium.java) 管理。更新或移除模板不改写已经初始化的介质。要重做系统盘，先备份重要数据，再刻录新盘。联机只同步名称、颜色、标识和容量等元数据，镜像不会通过此通道发给玩家。

## 给 Z80 提供 CP/M 文件

`config/oc2/data/<命名空间>/cpm/` 的文件会加入默认 CP/M 软盘。无需 JSON。软盘自带 `ZMAC.COM`、`ZML.COM`、`DEVLIB.INC` 等文件，OC2 还加入 `OCAPI.INC`、`REDSTN.Z80`、`REDWAIT.Z80`、`SERCHAT.Z80`。整盘覆盖 `oc2:block_devices/floppy/cpm.bin` 时使用覆盖盘原样内容。

自定义文件取最后一级文件名，使用可打印 ASCII 的 8.3 格式。纯 ASCII 文本会转为 CRLF 行尾、追加 `1A` 十六进制结束符。二进制保持原样。转换后每个文件最多 16 KiB。内置文件优先，自定义文件按路径字典序先到先得，重名、非法名称或空间不足的文件会记录警告并跳过。实现见 [CpmImage.java](../../src/main/java/li/cil/oc2/media/CpmImage.java)。

## 给 RISC-V 提供只读文件

RISC-V 的 `/mnt/builtin` 是独立的只读 9P 文件系统。`config/oc2/data/<命名空间>/file_systems/` 下的每一层由同名 JSON 和 ZIP 组成。上例的 `programs.json` 可写 `{"order": 100}`。把脚本放在 `programs.zip` 中的 `bin/hello.lua`，挂载后路径为 `/mnt/builtin/bin/hello.lua`。该文件层只供 RISC-V 使用。

`order` 默认为 0，数值大的层覆盖较小的层。同序号按命名空间和路径字典序靠后的层覆盖之前的层。内置脚本层为 `oc2/scripts`，序号 0。外部层最多 64 份描述文件，每份最多 4 KiB。压缩包合计最多 32 MiB，解压合计最多 16 MiB，单文件最多 4 MiB，共 4096 项，含目录。路径支持中文，每段最多 255 个 UTF-8 字节。禁止绝对路径、反斜线、冒号和 `..`。详见 [BuiltinFileSystem.java](../../src/main/java/li/cil/oc2/fs/BuiltinFileSystem.java) 和 [LayerReader.java](../../src/main/java/li/cil/oc2/fs/LayerReader.java)。

## 来源与分发边界

上游 OC2 1.21.1 的 `gradle/libs.versions.toml` 固定了以下三个版本。随模组发布的四个二进制文件放在 [assets/oc2/media](../../src/main/resources/assets/oc2/media)，使用 GZIP 包装以保留原始字节。打包时保留 [META-INF/oc2/media](../../src/main/resources/META-INF/oc2/media) 下的许可和声明。

| 来源 | 取用内容 | 分发依据 |
|---|---|---|
| [oc-openos2 0.1.0](https://fnuecke.github.io/maven/li/cil/oc2/oc-openos2/0.1.0/oc-openos2-0.1.0.jar) | `generated/oc-openos2/disk.img` | 包内 MIT、第三方 NOTICES 和磁盘内 `/usr/share/keymaps/COPYING` |
| [sedna-buildroot 0.2.12](https://github.com/fnuecke/buildroot/tree/0.2.12/boot/sedna-fw) | 仅 `generated/firmware.bin` | 独立的 `boot/sedna-fw` 源文件采用 MIT，[构建定义](https://github.com/fnuecke/buildroot/blob/0.2.12/boot/sedna-fw/sedna-fw.mk) 标明 `SEDNA_FW_LICENSE = MIT`。Linux 根文件系统包含多套独立许可组件，由管理员另行提供 |
| [sedna-cpm 0.4.0](https://github.com/fnuecke/sedna-cpm/tree/0.4.0) | `generated/bootrom.bin`、`generated/cpm.img` | [引导固件和工具 MIT](https://github.com/fnuecke/sedna-cpm/blob/0.4.0/LICENSE)，[CCP 和 BDOS 授权](https://github.com/brouhaha/cpm22/blob/01018abbccce0bdf4874b0b2ed1a048c5fcc2987/LICENSE.txt)，[ED 和 STAT 授权](https://github.com/ivop/cpm22-from-source/blob/1f1767dad466674f267beeb5aa00b9dbe4eaca52/LICENSE)，[ZMAC 和 ZML 授权](https://github.com/fnuecke/sedna-cpm/blob/0.4.0/vendor/hawley/README.md) |
| OC2 1.21.1，`common/src/main/resources/data/oc2/cpm` | 四个 CP/M 示例与头文件 | [OC2 MIT](../../src/main/resources/META-INF/oc2/LICENSE-oc2.txt) |

四份原始镜像的 SHA-256 及在 JAR 中的对应文件见[介质来源清单](../../src/main/resources/META-INF/oc2/media/SOURCES.txt)。[MediaImagesTest](../../src/test/java/li/cil/oc2/media/MediaImagesTest.java) 覆盖内置介质、CP/M 文件内容、自定义镜像、容量检查和登录清单的边界行为。
