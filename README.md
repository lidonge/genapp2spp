# IBM CICS GENAPP → S++ pilot

本地试点覆盖客户新增、查询、更新以及 Motor 保单新增、查询、更新和删除。业务规则用 Basic SDK 生成和执行。Java APP 适配器连接定长 COMMAREA 与 H2，并模拟 VSAM 记录访问。CICS oracle 由固定版本 cobol2java 生成，使用独立 H2 数据库运行同一批合成用例。 [试点报告](REPORT.md) · [一页演示](DEMO.md)

## 本地复现

以下命令从试点仓库根目录执行。已有源码 clone 可直接使用。新 clone 使用独立工作目录并立即配置维护者指定的 Git identity。

```bash
mkdir -p .work
git clone --no-checkout https://github.com/cicsdev/cics-genapp .work/upstream
git -C .work/upstream config user.name Claude && git -C .work/upstream config user.email noreply@anthropic.com
git -C .work/upstream checkout --detach "$(cat upstream.sha)"
python3 tools/inventory.py .work/upstream
```

从已有维护者 checkout 导出固定 Git 对象到独立 scratch，构建 oracle JAR。Maven 缓存副本留在 NVMe。

```bash
export JAVA_HOME=/home/lidong/sppj/jdk/current
export PATH="$JAVA_HOME/bin:$PATH"
mkdir -p /tmp/cxTmp1 .work
export GENAPP_BUILD_ROOT="$(mktemp -d /tmp/cxTmp1/genapp-feat-pilot.XXXXXX)"
export GENAPP_MAVEN="$(mktemp -d "$PWD/.work/genapp-maven.XXXXXX")"
mkdir "$GENAPP_BUILD_ROOT/cobol2java" "$GENAPP_BUILD_ROOT/sppframe"
git -C "$HOME/sppj/c2jfix/cobol2java-cics" archive 710e8390 | tar -x -C "$GENAPP_BUILD_ROOT/cobol2java"
git -C "$HOME/sppj/c2jfix/sppframe-cics" archive 595f8e70 | tar -x -C "$GENAPP_BUILD_ROOT/sppframe"
cp -a --reflink=auto "$HOME/sppj/m2/c2jcompile-dev/." "$GENAPP_MAVEN/"
"$HOME/sppj/heavy.sh" -m 4 -- mvn -B -o -f "$GENAPP_BUILD_ROOT/sppframe/pom.xml" \
    -Dmaven.repo.local="$GENAPP_MAVEN" -Dmaven.test.skip=true install
"$HOME/sppj/heavy.sh" -m 4 -- mvn -B -o -f "$GENAPP_BUILD_ROOT/cobol2java/pom.xml" \
    -Dmaven.repo.local="$GENAPP_MAVEN" -Dmaven.test.skip=true package
export GENAPP_CONVERTER_JAR="$GENAPP_BUILD_ROOT/cobol2java/convertor/target/convertor-1.0-SNAPSHOT.jar"
```

```bash
export JAVA_HOME=/home/lidong/sppj/jdk/current
export BASIC_CLI_JAR="$HOME/sppj/spplang-cd2/basic/sdk-tools/basic-cli/target/spp-basic-cli-1.0-SNAPSHOT.jar"
"$HOME/sppj/heavy.sh" -m 4 -- tools/build-oracle.sh
"$HOME/sppj/heavy.sh" -m 4 -- tools/build-spp.sh
mkdir -p .work/genapp-feat-pilot/replay
for program in LGACUS01 LGICUS01 LGAPOL01 LGIPOL01 LGUPOL01 LGDPOL01 LGUCUS01 LGUCDB01 LGUCVS01; do
    "$HOME/sppj/heavy.sh" -m 4 -- python3 tools/difftest.py \
        --program "$program" --output ".work/genapp-feat-pilot/replay/$program-difftest.json" || exit
    cmp "evidence/$program-difftest.json" ".work/genapp-feat-pilot/replay/$program-difftest.json" || exit
done
"$HOME/sppj/heavy.sh" -m 4 -- python3 tools/difftest.py \
    --lifecycle --output .work/genapp-feat-pilot/replay/motor-lifecycle.json
cmp evidence/motor-lifecycle.json .work/genapp-feat-pilot/replay/motor-lifecycle.json
```

`GENAPP_H2_JAR`、`GENAPP_SDK_M2` 和 `GENAPP_UPSTREAM` 可指定本地工具或源码位置。Oracle 和 S++ 的生成目录默认为 `.work/genapp-feat-pilot/`，可用 `GENAPP_WORK` 指定绝对路径。工具链哈希见证据。 [工具链](evidence/toolchain.md) · [许可与署名](NOTICE)
