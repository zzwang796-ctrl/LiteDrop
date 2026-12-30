# 双端构建 · 将安卓直传服务 Mobile.java 加入编译
$ErrorActionPreference='Stop'
$signRoot=if($env:LITEDROP_SIGN_DIR){$env:LITEDROP_SIGN_DIR}else{Join-Path (Split-Path -Parent $PSScriptRoot) '安卓签名'}
$p12=Join-Path $signRoot 'local.p12'
$passwordFile=Join-Path $signRoot 'local.key'
if(!(Test-Path -LiteralPath $p12 -PathType Leaf) -or !(Test-Path -LiteralPath $passwordFile -PathType Leaf)){
  throw "缺少安卓签名文件。请检查 $signRoot 中的 local.p12 和 local.key。为确保覆盖升级，已停止编译。"
}
Set-Location $PSScriptRoot
$bt="$pwd\android-15"
$jar="$pwd\android-35\android.jar"
function Check-Build { if($LASTEXITCODE -ne 0){throw "Build error $LASTEXITCODE"} }
New-Item -Force -ItemType Directory classes03,dex,dist | Out-Null
& C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe /optimize+ /lib:C:\Windows\Microsoft.NET\Framework64\v4.0.30319\WPF /r:PresentationCore.dll,PresentationFramework.dll,WindowsBase.dll,System.Xaml.dll /resource:src\Glass.xaml,Glass.xaml /target:winexe /win32icon:src\drop.ico /nologo /out:dist\LiteDrop.exe src\*.cs
Check-Build
& "$bt\aapt2.exe" compile --dir src/res -o resources.zip
Check-Build
& "$bt\aapt2.exe" link -I $jar --manifest src/AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 35 -o base.apk --java generated resources.zip
Check-Build
javac -encoding UTF-8 --release 8 -classpath $jar -d classes03 src/Link.java src/Mobile.java src/Main.java generated/app/litedrop/R.java
Check-Build
jar cf classes.jar -C classes03 .
Check-Build
java -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $jar --output dex classes.jar
Check-Build
Push-Location dex
& "$bt\aapt.exe" add ..\base.apk classes.dex
Check-Build
Pop-Location
& "$bt\zipalign.exe" -f 4 base.apk aligned.apk
Check-Build
$env:DROP_KS=[System.Net.NetworkCredential]::new('',(Get-Content -LiteralPath $passwordFile | ConvertTo-SecureString)).Password
try{
 java -jar "$bt\lib\apksigner.jar" sign --ks $p12 --ks-pass env:DROP_KS --v4-signing-enabled false --out dist\LiteDrop.apk aligned.apk
 Check-Build
}finally{Remove-Item Env:DROP_KS}
java -jar "$bt\lib\apksigner.jar" verify --verbose dist\LiteDrop.apk
Check-Build
& "$bt\zipalign.exe" -c 4 dist\LiteDrop.apk
Check-Build
& "$bt\aapt.exe" dump badging dist\LiteDrop.apk | Select-Object -First 18
Get-ChildItem dist






