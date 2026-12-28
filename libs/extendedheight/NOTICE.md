# Extended Height 1.1.4

Upstream [Grihail/extended-height](https://github.com/Grihail/extended-height/releases/tag/1.1.4), commit 36068c76fff9e9b41a37bcfc6f06bfe916669120, licensed under LGPL v3. See COPYING and COPYING.LESSER.

The three release artifacts are unmodified. MessTech embeds the matching dev or release classes and resources, replaces the loading plugin and FML entry point with conditional startup code, and integrates automatic fixed-height registration and migration. The generated chunk layout mixin uses WrapOperation to preserve ArchaicFix biome initialization. The upstream source archive, licenses and integration sources are included under META-INF/extendedheight. The library can be rebuilt from the linked tag and the corresponding jars replaced here before rebuilding MessTech.

MessTech also builds the World mixin from the 1.1.4 source with priority 1001 so the two column scan constants can be injected into BugTorch's priority-1000 overwrite.

| File | SHA-256 |
| --- | --- |
| extendedheight-1.1.4.jar | 6bdcd9e8cafcad7c60f8d2edd2699416396e6490461b313bbb931f1982449595 |
| extendedheight-1.1.4-dev.jar | 3d16dd4a7d89016fc65228449b296459a59f4f3bbba1abe4d1d75b4a05ee14f6 |
| extendedheight-1.1.4-sources.jar | f1ec80141f76838ba11e3f2bb5a9f97c39682aaec7457fba80464bf7e2022502 |
