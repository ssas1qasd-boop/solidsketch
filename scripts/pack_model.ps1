# Owner 2026-12-03 (Qwen3-VL-4B): puts the model AND its vision part (mmproj) into the debug APK. PowerShell, project folder:
#   powershell -ExecutionPolicy Bypass -File scripts\pack_model.ps1 [-Dir <folder>] [-PartBytes 1073741824]
# Default folder: %USERPROFILE%\Downloads (Qwen3-VL-4B-Instruct-Q4_0.gguf and mmproj-F16.gguf, from Hugging Face
# unsloth/Qwen3-VL-4B-Instruct-GGUF). Checks sizes and sha256, splits each into parts of 1 GiB (assets over 2 GiB are not
# safe on Android) as partNNN.gguf (stored uncompressed, noCompress "gguf") + manifest.tsv: the model in
# app\src\debug\assets\model\, the mmproj in app\src\debug\assets\mmproj\. The app joins the parts on the first start and
# checks the sha256 again. Same output as scripts/pack_model.sh. Safe to run again (temporary folder, .done last). Git-ignored.
param(
  [string]$Dir = (Join-Path $env:USERPROFILE "Downloads"),
  [long]$PartBytes = 1073741824
)
$ErrorActionPreference = "Stop"
Set-Location (Split-Path -Parent $PSScriptRoot)

function Pack($Name, [long]$Size, $Sha, $Out) {
  $Model = Join-Path $Dir $Name
  if (-not (Test-Path $Model)) { throw "Not found: $Model" }
  $len = (Get-Item $Model).Length
  if ($len -ne $Size) { throw "$Model is $len bytes, expected $Size" }
  if ((Test-Path "$Out\.done") -and ((Get-Content "$Out\.done" -Raw) -match $Sha)) { Write-Host "$Name already packed ($Out\.done)"; return }
  Write-Host "checking sha256 of $Model (about a minute per GB)"
  $got = (Get-FileHash -Algorithm SHA256 $Model).Hash.ToLower()
  if ($got -ne $Sha) { throw "$Name sha256 $got, expected $Sha" }
  $tmp = "$Out.tmp"
  if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
  New-Item -ItemType Directory -Force $tmp | Out-Null
  $lines = @("model`t$Name`t$Size`t$Sha")
  $in = [System.IO.File]::OpenRead($Model)
  $buf = New-Object byte[] (4MB)
  $i = 0
  try {
    while ($in.Position -lt $in.Length) {
      $pname = "part{0:D3}.gguf" -f $i
      $ppath = Join-Path (Resolve-Path $tmp) $pname
      $o = [System.IO.File]::Create($ppath)
      $left = [Math]::Min($PartBytes, $in.Length - $in.Position)
      while ($left -gt 0) {
        $n = $in.Read($buf, 0, [int][Math]::Min($buf.Length, $left))
        if ($n -le 0) { throw "unexpected end of $Model" }
        $o.Write($buf, 0, $n); $left -= $n
      }
      $o.Close()
      $psha = (Get-FileHash -Algorithm SHA256 $ppath).Hash.ToLower()
      $lines += "part`t$pname`t$((Get-Item $ppath).Length)`t$psha"
      Write-Host "  $Name $pname done"
      $i++
    }
  } finally { $in.Close() }
  # LF line ends, no BOM (the app reads them with split on tabs)
  [System.IO.File]::WriteAllText((Join-Path (Resolve-Path $tmp) "manifest.tsv"), (($lines -join "`n") + "`n"))
  [System.IO.File]::WriteAllText((Join-Path (Resolve-Path $tmp) ".done"), "$Sha $(Get-Date -Format s)`n")
  if (Test-Path $Out) { Remove-Item -Recurse -Force $Out }
  Move-Item $tmp $Out
  Get-Content "$Out\manifest.tsv"
  Write-Host "OK: $Out ($i parts)"
}

Pack "Qwen3-VL-4B-Instruct-Q4_0.gguf" 2375774496 "09965766e92778b591ab9da5209463b843d000449b38d909055b399d8dbd3d76" "app\src\debug\assets\model"
Pack "mmproj-F16.gguf" 836180640 "1b9f4e92f0fbda14d7d7b58baed86039b8a980fe503d9d6a9393f25c0028f1fc" "app\src\debug\assets\mmproj"
Write-Host "Next: bash scripts/check_before_build.sh, then the build (docs/ai/PC-BUILD.md)"
