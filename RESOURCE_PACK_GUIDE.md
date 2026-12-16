# Installing the resource pack (ElementalPack.zip)

The mythic weapon textures, core textures and custom energy bubbles all live in `ElementalPack.zip`. A server can send ONE
pack, so this is your textures and the plugin's extras merged together. There are two parts: put the zip on the internet,
then tell the plugin where it is. The plugin does the rest (it checks the file and works out the SHA-1 for you).

## Part 1: check the zip
1. Open `ElementalPack.zip`. You must see `pack.mcmeta`, `pack.png`, `README.txt` and an `assets` folder right away.
   If you only see one folder (e.g. `ElementalPack`) and everything is inside it, the zip is wrong: select the files
   INSIDE the folder and zip those instead.
2. `pack.mcmeta` contains `"pack_format": 97`. That matches Minecraft 26.3. If your server/client is a different version,
   the game shows a "made for a different version" warning. Look up that version's pack format and edit the number.

## Part 2: get a DIRECT download link (GitHub is the easiest, you already use it)
1. On GitHub open your repository, click **Releases** (right side), then **Create a new release**.
2. Click **Choose a tag**, type `pack-1`, choose **Create new tag**.
3. Title it anything. Drag `ElementalPack.zip` into the **Attach binaries** box and wait for the upload to finish.
4. Click **Publish release**.
5. On the release page, under Assets, **right-click `ElementalPack.zip` -> Copy link address.**
   It looks like `https://github.com/YOURNAME/YOURREPO/releases/download/pack-1/ElementalPack.zip`.
6. TEST IT: paste the link into a browser. The zip must start downloading immediately. If you see a web page, it is NOT a
   direct link and Minecraft cannot use it.

Other hosts work too, but only if the link downloads the file straight away. A Google Drive / Dropbox / MediaFire *share* link
is a web page. (Dropbox: change `dl=0` at the end to `dl=1`.)

## Part 3: tell the plugin
1. Open the plugin's `config.yml` (in `plugins/ElementalPowers/` on your host).
2. Find the `resource-pack:` section and paste your link between the quotes:
   ```yaml
   resource-pack:
     url: "https://github.com/YOURNAME/YOURREPO/releases/download/pack-1/ElementalPack.zip"
     required: false
     prompt: "ElementalPowers textures"
   ```
   (`required: true` kicks anyone who declines the pack.)
3. IMPORTANT: leave your host's own "resource pack" box / `resource-pack=` line in server.properties EMPTY, so the two don't fight.
4. Restart the server.

## Part 4: check it worked
1. Read the console right after the restart. You want a line like:
   `Resource pack OK: 530 KB, SHA-1 4f2a... (https://...)`
   If you instead see `Resource pack problem: ...` the message says exactly what is wrong (answered HTTP 404 = wrong link,
   did not return a zip = it was a web page, etc.).
2. Join the server. After a second you get a prompt: click **Yes**.
3. In the console you will see `Resource pack status for <you>: SUCCESSFULLY_LOADED`.
4. Run `/mythic give radiance` (as an op): it should look like your Radiance texture, not a purple/black checkerboard.

## If something goes wrong
- **Purple-and-black checkerboard on the weapons:** the pack isn't loaded on your client. Open Multiplayer > select the server >
  Edit > set **Server Resource Packs** to *Enabled* (or Prompt), then rejoin. Or the pack failed: check the console.
- **"Could not download" / FAILED_DOWNLOAD:** the link isn't direct, is private, or the host blocks Minecraft. Use a GitHub release.
- **Prompt never appears:** the link isn't set, the server wasn't restarted, or the host's own resource-pack setting is overriding it.
- **You updated the pack:** upload it as a NEW release (new tag, e.g. `pack-2`) and use the new link, then restart.
  (Clients keep a cached copy per link, a new link guarantees everybody re-downloads.)
- **Core textures / bubbles:** only appear after you set `core-item-model`, `gold-core-item-model` or
  `energy-bubble-style: custom` in config.yml (see the comments there). The mythic weapons need no setting.
