$ErrorActionPreference = 'Stop'
$root = 'D:\a21s_fm'
$zig   = 'C:\Users\hmadh\AppData\Local\Temp\opencode\zig\zig-x86_64-windows-0.17.1\zig.exe'
if (-not (Test-Path $zig)) {
    $cand = Get-ChildItem 'C:\Users\hmadh\AppData\Local\Temp\opencode\zig' -Recurse -Filter 'zig.exe' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cand) { $zig = $cand.FullName } else { throw "zig.exe not found" }
}
New-Item -ItemType Directory -Force -Path "$root\out" | Out-Null

Write-Output "== zig cc (aarch64-linux-musl, static) =="
& $zig cc -target aarch64-linux-musl -O2 -static -Wall -Wno-unused-result `
    -o "$root\out\fmctl" "$root\src\fmctl.c"
if ($LASTEXITCODE -ne 0) { throw "zig cc failed" }

$f = Get-Item "$root\out\fmctl"
"fmctl: {0} bytes" -f $f.Length
# sanity: ELF64 aarch64 static
$b = [System.IO.File]::ReadAllBytes($f.FullName)
"magic: {0}  machine: 0x{1:X2}{2:X2}" -f (($b[0..3] | ForEach-Object { '{0:X2}' -f $_ }) -join ' '), $b[19], $b[18]
