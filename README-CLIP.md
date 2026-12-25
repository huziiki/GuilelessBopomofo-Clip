# 樸實注音＋剪貼簿

主要由 **Claude** 製作。

這是 [樸實注音（Guileless Bopomofo）](https://github.com/hiroshiyui/GuilelessBopomofo) 的改版，跟原版一樣以 GPLv3 授權。App ID 是 `org.ghostsinthelab.apps.guilelessbopomofo.clip`，可以跟原版同時安裝。

## 加了什麼

- **剪貼簿紀錄**：這個鍵盤在使用中時，複製的文字和圖片會存在手機裡，從鍵盤上方的「剪貼簿」按鈕可以叫出來再貼上。往右滑就刪除，長按可以釘選；標記為敏感的內容（例如密碼）不會存。
- **邊打邊出詞**：不用按空白鍵，候選列會直接顯示整句和替換詞，只打聲母也行（例如 ㄨㄇㄐㄉㄔㄈ → 我們幾點出發）。
- **記住選過的詞**：選過的句子會加進新酷音的使用者詞庫，下次排在前面。
- **常用口語句子**：內建兩百多句日常用語，清單在 [common-sentences/sentences.txt](common-sentences/sentences.txt)。
- **標點**：按「，」會直接送出，問句會自動改成「？」。
- **空白鍵左右滑**：滑一次打一個英文單字，打完按空白鍵回到注音；再滑一次固定在英文。
- **倒退鍵按住三秒**：刪除游標前的整行。
- **語音輸入按鈕**：切換到手機上的語音輸入法。

## 安裝與自動更新

1. 在手機上安裝 [Obtainium](https://github.com/ImranR98/Obtainium)。
2. 在 Obtainium 按「新增 App」，貼上這個專案的網址。
3. 安裝後，到「設定 → 一般 → 鍵盤清單」啟用「樸實注音＋剪貼簿」，再把它設成預設鍵盤。

之後發布新版時，Obtainium 會通知你更新，或依設定自動更新。

## 自行建置

需要的工具跟原版一樣，請見 [README.md](README.md)。在 Windows 上建置之前，要先對 libchewing 子模組套用 [patches/libchewing-windows-host-build.patch](patches/libchewing-windows-host-build.patch)。

- 常用句子的注音表由 `common-sentences/make.py` 產生。
- 讀音表由 `common-sentences/make_readings.py` 產生。
- 正式版的簽章設定放在 `keystore.properties`，這個檔案不放進版本控制。
