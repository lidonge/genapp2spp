# IBM CICS GENAPP → S++ pilot

本地试点覆盖客户新增、客户查询以及 Motor 保单新增、查询、更新和删除。业务规则用 Basic SDK 生成和执行。Java APP 适配器连接定长 COMMAREA 与 H2，并模拟 VSAM 记录访问。CICS oracle 由固定版本 cobol2java 生成，使用独立 H2 数据库运行同一批合成用例。 [试点报告](REPORT.md) · [一页演示](DEMO.md)

## 本地复现

以下命令从试点仓库根目录执行。已有源码 clone 可直接使用。新 clone 使用独立工作目录并立即配置维护者指定的 Git identity。

```bash
mkdir -p .work
git clone --no-checkout https://github.com/cicsdev/cics-genapp .work/upstream
git -C .work/upstream config user.name Claude && git -C .work/upstream config user.email noreply@anthropic.com
git -C .work/upstream checkout --detach "$(cat upstream.sha)"
python3 tools/inventory.py .work/upstream
```

```bash
export JAVA_HOME=/home/lidong/sppj/jdk/current
export BASIC_CLI_JAR="$HOME/sppj/spplang-cd2/basic/sdk-tools/basic-cli/target/spp-basic-cli-1.0-SNAPSHOT.jar"
"$HOME/sppj/heavy.sh" -m 4 -- tools/build-oracle.sh
"$HOME/sppj/heavy.sh" -m 4 -- tools/build-spp.sh
mkdir -p .work/genapp-feat-pilot/replay
for program in LGACUS01 LGICUS01 LGAPOL01 LGIPOL01 LGUPOL01 LGDPOL01; do
    "$HOME/sppj/heavy.sh" -m 4 -- python3 tools/difftest.py \
        --program "$program" --output ".work/genapp-feat-pilot/replay/$program-difftest.json" || exit
    cmp "evidence/$program-difftest.json" ".work/genapp-feat-pilot/replay/$program-difftest.json" || exit
done
"$HOME/sppj/heavy.sh" -m 4 -- python3 tools/difftest.py \
    --lifecycle --output .work/genapp-feat-pilot/replay/motor-lifecycle.json
cmp evidence/motor-lifecycle.json .work/genapp-feat-pilot/replay/motor-lifecycle.json
```

`GENAPP_CONVERTER_JAR`、`GENAPP_H2_JAR`、`GENAPP_SDK_M2` 和 `GENAPP_UPSTREAM` 可指定本地工具或源码位置。工具链哈希见证据。编译、转换日志和生成代码只在 `.work/genapp-feat-pilot/` 下。 [工具链](evidence/toolchain.md) · [许可与署名](NOTICE)
