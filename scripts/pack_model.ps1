# AI-0d (owner 2026-11-26): puts the Gemma model into the debug APK. Run in PowerShell from the project folder:
#   powershell -ExecutionPolicy Bypass -File scripts\pack_model.ps1 [-Model <path>] [-PartBytes 1073741824]
# Default model path: %USERPROFILE%\Downloads\gemma-4-E2B-it_qualcomm_sm8750.litertlm
# Checks the size and sha256 (Hugging Face litert-community/gemma-4-E2B-it-litert-lm, commit 6b78abd0), splits it into parts of
# 1 GiB (assets over 2 GiB are not safe on Android) in app\src\debug\assets\model\ as partNNN.litertlm (stored uncompressed,
# noCompress "litertlm") + manifest.tsv. The app joins the parts into its files folder on the first start and checks the sha256
# again. Same output as scripts/pack_model.sh. Safe to run again (temporary folder, .done marker last). Git-ignored.
param(
  [string]$Model = (Join-Path $env:USERPROFILE "Downloads\gemma-4-E2B-it_qualcomm_sm8750.litertlm"),
  [long]$PartBytes = 1073741824
)
$ErrorActionPreference = "Stop"
Set-Location (Split-Path -Parent $PSScriptRoot)
$Name = "gemma-4-E2B-it_qualcomm_sm8750.litertlm"
$Size = 3016294400
$Sha = "41dd675fbe735b6029012b5576a5716bac614fd8156de0128db4c9dff3cebd4e"
$Out = "app\src\debug\assets\model"
if (-not (Test-Path $Model)) { throw "Model not found: $Model" }
$len = (Get-Item $Model).Length
if ($len -ne $Size) { throw "$Model is $len bytes, expected $Size" }
if ((Test-Path "$Out\.done") -and ((Get-Content "$Out\.done" -Raw) -match $Sha)) { Write-Host "model already packed ($Out\.done)"; exit 0 }
Write-Host "checking sha256 of $Model (3 GB, about a minute)"
$got = (Get-FileHash -Algorithm SHA256 $Model).Hash.ToLower()
if ($got -ne $Sha) { throw "sha256 $got, expected $Sha" }
$tmp = "$Out.tmp"
if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
New-Item -ItemType Directory -Force $tmp | Out-Null
$lines = @("model`t$Name`t$Size`t$Sha")
$in = [System.IO.File]::OpenRead($Model)
$buf = New-Object byte[] (4MB)
$i = 0
try {
  while ($in.Position -lt $in.Length) {
    $pname = "part{0:D3}.litertlm" -f $i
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
    Write-Host "  $pname done"
    $i++
  }
} finally { $in.Close() }
# LF line ends, no BOM (the app reads them with split on tabs)
[System.IO.File]::WriteAllText((Join-Path (Resolve-Path $tmp) "manifest.tsv"), (($lines -join "`n") + "`n"))
[System.IO.File]::WriteAllText((Join-Path (Resolve-Path $tmp) ".done"), "$Sha $(Get-Date -Format s)`n")
if (Test-Path $Out) { Remove-Item -Recurse -Force $Out }
Move-Item $tmp $Out
Get-Content "$Out\manifest.tsv"
Write-Host "OK: $Out ($i parts). Next: bash scripts/gradlew.sh assembleDebug (Git Bash)"
