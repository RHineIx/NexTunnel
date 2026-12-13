import re, pathlib
src = pathlib.Path.home()/"workspace/nextunnel/tools/tabler-svg"
dst = pathlib.Path.home()/"workspace/nextunnel/app/src/main/res/drawable"
for svg in sorted(src.glob("*.svg")):
    text = svg.read_text()
    paths = re.findall(r'<path(?![^>]*stroke="none")[^>]*\sd="([^"]+)"', text)
    name = "ic_tabler_" + svg.stem.replace("-", "_")
    body = "\n".join(
        f'    <path\n'
        f'        android:pathData="{d}"\n'
        f'        android:fillColor="#00000000"\n'
        f'        android:strokeColor="#FFFFFF"\n'
        f'        android:strokeWidth="2"\n'
        f'        android:strokeLineCap="round"\n'
        f'        android:strokeLineJoin="round" />'
        for d in paths
    )
    xml = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Tabler Icons (MIT) - {svg.stem} - https://tabler.io/icons -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24"
    android:tint="?attr/colorControlNormal">
{body}
</vector>
'''
    (dst/f"{name}.xml").write_text(xml)
    print(name, len(paths))
