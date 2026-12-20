# Images and other assets

## README guides

The six [illustrated guides](images/) are lossless WebP files for the README. They show
how to use Toolkit with INAIR OS, Android, Shizuku and compatible hardware. The APK
doesn’t include these guides.

The Pod widgets guide uses drawings of the USB-C IR adapters and the AnyMote Home
hub. The DEPSTECH borescope illustration was generated from the project author’s
reference photos. The Earth header in the Shizuku pairing guide was also generated.

Third-party names, logos, interface artwork and screenshots belong to their respective
owners. This includes the AnyMote lettering and house symbol on the illustrated hub.
Toolkit uses them to identify products and demonstrate features. Toolkit’s MIT license
doesn’t grant rights to those third-party materials.

## App resources

Toolkit’s original artwork is available under the project’s MIT license. The Resources
buttons share a single external-link symbol (`ic_external_link.xml`). This symbol and
the circular update arrow (`ic_update.xml`) were drawn for Toolkit. The names on
the buttons identify the linked services.

| File | What it is | Origin and license |
|---|---|---|
| `res/drawable-nodpi/toolkit_starfield.webp`, `toolkit_starfield_half.webp` | The app background: a starry sky with the Milky Way over the night side of the Earth (full size and a half-size copy with the same pixels averaged) | Generated with Google Gemini's image model by the project author, then cleaned of compression blocks, scaled to 3840 × 2160 and toned so text stays readable. Under the project's MIT license. |
| `res/drawable-nodpi/inair_font_atlas.png` | The bitmap font used to draw text on the glasses and the Pod's screen (regular and bold, ASCII) | Drawn from DejaVu Sans and DejaVu Sans Bold. DejaVu fonts are under the Bitstream Vera and Arev fonts licenses (DejaVu's own changes are public domain), which allow redistribution in a larger software package with the notice; the full text is in [THIRD_PARTY_NOTICES.txt](../THIRD_PARTY_NOTICES.txt) and on the app's Open-source licenses page. |
| `res/drawable-nodpi/pod_screenshot_frame.png` | A picture of the Pod used to frame Pod screenshots | Drawn for this project from plain shapes (no photo), under the project's license. |
