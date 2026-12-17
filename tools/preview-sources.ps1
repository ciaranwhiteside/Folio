#requires -Version 7.4
# Rebuild the 0.1 source companion from public upstream archives only.
$ErrorActionPreference = 'Stop'
$dir = "$PSScriptRoot/../build/sources-0.1"
New-Item -ItemType Directory -Force $dir | Out-Null
$sources = [ordered]@{
    'java-libkiwix-2.7.0' = 'kiwix/java-libkiwix/2.7.0'
    'libkiwix-14.2.1' = 'kiwix/libkiwix/14.2.1'
    'libzim-9.8.2' = 'openzim/libzim/9.8.2'
    'kiwix-build' = 'kiwix/kiwix-build/0c18c758289d426335c42c9068355fdc7caac4a1'
    'kiwix-build-14.2.1' = 'kiwix/kiwix-build/23ecf5b8209acf705aa702fd040ea0f75c077829'
    'xapian-core-1.4.23' = 'https://dev.kiwix.org/kiwix-build/xapian-core-1.4.23.tar.xz'
    'libmicrohttpd-0.9.76' = 'https://dev.kiwix.org/kiwix-build/libmicrohttpd-0.9.76.tar.gz'
    'mustache-4.1' = 'https://dev.kiwix.org/kiwix-build/mustache-4.1.tar.gz'
    'pugixml-1.15' = 'https://dev.kiwix.org/kiwix-build/pugixml-1.15.tar.gz'
    'xz-5.2.6' = 'https://dev.kiwix.org/kiwix-build/xz-5.2.6.tar.gz'
    'zstd-1.5.7' = 'https://dev.kiwix.org/kiwix-build/zstd-1.5.7.tar.gz'
    'zlib-1.3.1' = 'madler/zlib/v1.3.1'
    'curl-8.4.0' = 'https://curl.se/download/curl-8.4.0.tar.xz'
    'icu4c-73.2' = 'https://github.com/unicode-org/icu/releases/download/release-73-2/icu4c-73_2-src.tgz'
    'lame-3.100' = 'https://downloads.sourceforge.net/project/lame/lame/3.100/lame-3.100.tar.gz'
    'srt-1.5.6' = 'Haivision/srt/v1.5.6'
    'openh264-2.6.0' = 'cisco/openh264/v2.6.0'
    'zlib-1.3.2' = 'madler/zlib/v1.3.2'
    'speex-1.2.1' = 'xiph/speex/Speex-1.2.1'
    'opus-1.3.1' = 'xiph/opus/v1.3.1'
    'opencore-amr-0.1.6' = 'https://downloads.sourceforge.net/project/opencore-amr/opencore-amr/opencore-amr-0.1.6.tar.gz'
    'vo-amrwbenc-0.1.3' = 'https://downloads.sourceforge.net/project/opencore-amr/vo-amrwbenc/vo-amrwbenc-0.1.3.tar.gz'
    'openssl-3.5.7' = 'openssl/openssl/openssl-3.5.7'
    'libvpx-1.16.0' = 'webmproject/libvpx/v1.16.0'
    'freetype-2.14.3' = 'freetype/freetype/VER-2-14-3'
    'harfbuzz-14.3.0' = 'harfbuzz/harfbuzz/14.3.0'
    'mfx-dispatch-1.35.1' = 'lu-zero/mfx_dispatch/1.35.1'
    'nv-codec-headers-13.1.15.0' = 'FFmpeg/nv-codec-headers/n13.1.15.0'
    'libxml2-2.9.12' = 'GNOME/libxml2/v2.9.12'
    'libwebp-1.6.0' = 'webmproject/libwebp/v1.6.0'
    'libaom-3.14.1' = 'https://storage.googleapis.com/aom-releases/libaom-3.14.1.tar.gz'
    'svt-av1-4.2.0' = 'https://gitlab.com/AOMediaCodec/SVT-AV1/-/archive/v4.2.0/SVT-AV1-v4.2.0.tar.gz'
    'zimg-3.0.6' = 'sekrit-twc/zimg/release-3.0.6'
    'ffmpeg-8.1.2' = 'FFmpeg/FFmpeg/n8.1.2'
    'javacpp-presets-1.5.14' = 'bytedeco/javacpp-presets/1.5.14'
    'javacpp-1.5.14' = 'bytedeco/javacpp/1.5.14'
    'javacv-1.5.14' = 'bytedeco/javacv/1.5.14'
    'temurin-build' = 'adoptium/temurin-build/8d9fd6fa96e5066571a13823b07c2934e5958d8b'
    'temurin-21.0.13.1' = 'https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk-sources_21.0.13.1_2.tar.gz'
}
$manifest = foreach ($entry in $sources.GetEnumerator()) {
    $url = $entry.Value
    if (!$url.StartsWith('https:')) {
        $owner,$repo,$rev = $url.Split('/')
        $url = "https://codeload.github.com/$owner/$repo/tar.gz/$rev"
    }
    $name = "$($entry.Key).tar.gz"
    if ($url.EndsWith('.tar.xz')) { $name = "$($entry.Key).tar.xz" }
    $out = "$dir/$name"
    if (!(Test-Path $out)) {
        curl.exe --proto '=https' --retry 3 -fsSL $url -o "$out.partial"
        if ($LASTEXITCODE) { throw $url }
        tar.exe -tf "$out.partial" | Out-Null
        if ($LASTEXITCODE) { throw "Invalid archive $name" }
        Move-Item "$out.partial" $out
    }
    $sha = (Get-FileHash $out).Hash.ToLowerInvariant()
    if ($entry.Key -eq 'xapian-core-1.4.23' -and $sha -ne '30d3518172084f310dab86d262b512718a7f9a13635aaa1a188e61dc26b2288c') { throw 'Unexpected Xapian digest' }
    if ($entry.Key -eq 'temurin-21.0.13.1' -and $sha -ne '427e3eaec042f61c93258b5a42c86f3ddbad45a2ba95132dd4a3e3c07414bc8c') { throw 'Unexpected JDK digest' }
    [pscustomobject]@{File=$name;SHA256=$sha;Source=$url}
}
$expected = Import-Csv "$PSScriptRoot/../docs/credits/Sources.csv"
if (Compare-Object $expected $manifest -Property File,SHA256,Source) { throw 'Release source manifest mismatch' }
$manifest | Export-Csv "$dir/Sources.csv"
Copy-Item "$PSScriptRoot/../docs/credits/README.md" "$dir/README.md" -Force
Copy-Item "$PSScriptRoot/../docs/credits/FFmpeg.json" "$dir/FFmpeg.json" -Force
Copy-Item "$PSScriptRoot/../docs/credits/WindowsLibraries.csv" $dir -Force
$files = @($manifest.File) + @('Sources.csv','README.md','FFmpeg.json','WindowsLibraries.csv')
tar.exe -a -cf "$dir/../Folio-0.1-dependency-sources.zip" -C $dir @files
if ($LASTEXITCODE) { throw 'Source packaging failed' }
Get-FileHash "$dir/../Folio-0.1-dependency-sources.zip"
