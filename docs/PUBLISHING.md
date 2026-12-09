# GitHub 发布清单

仓库：`https://github.com/frantisheqgargula-afk/xust`，分支 `main`。
当前 Latest：**v2.2.3**（2026-12-07）。历史 tag：v2.2.0 / v2.2.1 / v2.2.2 / v2.2.3（另有早期的 v2.0 / v2.1）。
本机已装 `gh` CLI（v2.106.x，已登录），Release 与推送均可用命令行完成，无需网页操作。

## 0. 发布前检查

- [ ] 版本号：`app/build.gradle.kts` 的 `versionCode` / `versionName` 已递增
- [ ] 构建环境就绪：JDK 17 + Android SDK（platform + build-tools）+ `keystore.properties`（签名材料只留本机，绝不入库）
- [ ] 测试与构建：`./gradlew test assembleRelease`
- [ ] 产物：`app/build/outputs/apk/release/app-release.apk`，命名沿用 `xust-helper-v<版本>-release.apk`
- [ ] SHA-256 已计算：`sha256sum app/build/outputs/apk/release/app-release.apk`（Windows 用 `Get-FileHash -Algorithm SHA256`）
- [ ] README、`docs/RELEASE_NOTES_v<版本>.md`、`update.json` 已更新

### 姓名/隐私检查

- [ ] App 设置里的「关于开发者」与收款码已删除
- [ ] README / Release Notes 不含真实姓名、学号、好友账号
- [ ] 测试样本里的姓名/学号是虚构脱敏值
- [ ] 截图不含真实课表 / 教师名 / 学号 / 好友信息
- [ ] **提交作者必须是 noreply**：`git config user.name "frantisheqgargula-afk"`、`git config user.email "frantisheqgargula-afk@users.noreply.github.com"`
      历史里 `Initial commit 84c4703` 曾用真实邮箱 `frantisheqgargula@gmail.com`；如需清除须 `git filter-repo` 重写历史并强推（会改写所有 SHA）

### 敏感文件不得入库

```bash
git ls-files | grep -Ei "keystore|local.properties|\.apk$|\.aab$|\.jks$"   # 应为空
```

`.gitignore` 已覆盖 `*.apk *.aab *.jks keystore.properties /keystore/ local.properties build/`。

## 1. 提交与打 tag

```bash
git add -A
git commit -m "release: v<版本> <一句话摘要>"
git tag -a v<版本> -m "v<版本>"
git push origin main --tags
```

## 2. 创建 Release（gh 命令行）

```bash
gh release create v<版本> \
  "app/build/outputs/apk/release/xust-helper-v<版本>-release.apk" \
  --title "西科助手 v<版本>" \
  --notes-file "docs/RELEASE_NOTES_v<版本>.md" \
  --latest
```

## 3. 发布后必须同步 update.json（关键）

App 的 `AppUpdater` 通过 **GitHub Releases API**，并在校园网限流/超时时回退到
**jsDelivr / fastly / raw 托管的 `main` 分支 `update.json`**。因此每次发版后
**必须**更新仓库根目录 `update.json` 并推到 `main`，否则应用内检查更新会拿到旧版本或空数据：

```json
{
  "versionCode": <递增整数>,
  "versionName": "<x.y.z>",
  "tagName": "v<版本>",
  "apkName": "xust-helper-v<版本>-release.apk",
  "apkUrl": "https://github.com/frantisheqgargula-afk/xust/releases/download/v<版本>/xust-helper-v<版本>-release.apk",
  "apkSizeBytes": <字节数>,
  "sha256": "<APK 的 SHA-256>",
  "htmlUrl": "https://github.com/frantisheqgargula-afk/xust/releases/tag/v<版本>",
  "publishedAt": "<ISO8601 +08:00>",
  "changelog": "- 条目一\n- 条目二"
}
```

> `update.json` 必须保存为 **UTF-8（无 BOM）**，否则中文 changelog 会乱码。

## 4. 发布后验证

- [ ] 从 Release 下载 APK，覆盖安装到旧版本设备，确认课表数据保留
- [ ] Android 13+ 通知权限请求正常
- [ ] 应用内「检查更新」能读到新版本（验证 update.json 与 Release API 两条路径）
- [ ] 下载到的 APK 的 SHA-256 与 `update.json` / Release Notes 一致
- [ ] Release 页面无个人信息
