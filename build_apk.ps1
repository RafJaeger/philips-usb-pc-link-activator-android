# Builds PhilipsPcLink.apk with the Android SDK tools only (no Gradle).
[CmdletBinding()]
param([string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk")

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

$bt = Join-Path $Sdk 'build-tools\36.0.0'
$jar = Join-Path $Sdk 'platforms\android-35\android.jar'
$out = Join-Path $root 'build'
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path "$out\gen", "$out\classes", "$out\dex" | Out-Null

function Run($exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "$([IO.Path]::GetFileName($exe)) falhou (codigo $LASTEXITCODE)." }
}

Write-Host '1/6 recursos'
Run "$bt\aapt2.exe" @('compile', '--dir', 'res', '-o', "$out\res.zip")
Run "$bt\aapt2.exe" @('link', '-I', $jar, '--manifest', 'AndroidManifest.xml', '-o', "$out\base.apk",
    "$out\res.zip", '--java', "$out\gen", '--min-sdk-version', '21', '--target-sdk-version', '35',
    '--version-code', '12', '--version-name', '1.0.2')

Write-Host '2/6 compilando Java'
$sources = @(Get-ChildItem -Recurse -Filter *.java src, "$out\gen" | ForEach-Object { $_.FullName })
# --release 8 gives the Java 8 library (lambdas need LambdaMetafactory, absent
# from android.jar); d8 desugars the lambdas afterwards.
Run 'javac' (@('-encoding', 'UTF-8', '--release', '8', '-Xlint:-options', '-classpath', $jar,
    '-d', "$out\classes") + $sources)

Write-Host '3/6 dex'
$classes = @(Get-ChildItem -Recurse -Filter *.class "$out\classes" | ForEach-Object { $_.FullName })
Run "$bt\d8.bat" (@('--min-api', '21', '--lib', $jar, '--output', "$out\dex") + $classes)

Write-Host '4/6 empacotando'
Copy-Item "$out\base.apk" "$out\unaligned.apk"
Run 'jar' @('uf', "$out\unaligned.apk", '-C', "$out\dex", 'classes.dex')
Run "$bt\zipalign.exe" @('-p', '-f', '4', "$out\unaligned.apk", "$out\aligned.apk")

Write-Host '5/6 assinando'
$keystore = Join-Path $root 'debug.keystore'
if (-not (Test-Path $keystore)) {
    Run 'keytool' @('-genkeypair', '-keystore', $keystore, '-storepass', 'android', '-keypass', 'android',
        '-alias', 'teste', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000',
        '-dname', 'CN=Philips PC Link Teste')
}
$apk = Join-Path $root 'PhilipsPcLink.apk'
Run "$bt\apksigner.bat" @('sign', '--ks', $keystore, '--ks-pass', 'pass:android', '--key-pass', 'pass:android',
    '--out', $apk, "$out\aligned.apk")

Write-Host '6/6 verificando'
Run "$bt\apksigner.bat" @('verify', '--print-certs', $apk)
Write-Host "APK pronto: $apk"
