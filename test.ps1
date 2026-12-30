# 协议测试入口 · 加入电脑互传和安卓直传测试，失败时停止
Set-Location $PSScriptRoot
& C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe /nologo /out:Check.exe Test.cs src\Server.cs
if($LASTEXITCODE){throw "C# test compile failed"}
javac -encoding UTF-8 -d . src/Link.java Test.java
if($LASTEXITCODE){throw "Java test compile failed"}
java app.litedrop.Test
if($LASTEXITCODE){throw "Test failed"}
$dir=Join-Path $PSScriptRoot ("test-"+[guid]::NewGuid())
New-Item -ItemType Directory $dir | Out-Null
& C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe /nologo /out:"$dir\DesktopTest.exe" DesktopTest.cs src\Server.cs
if($LASTEXITCODE){throw "desktop test compile failed"}
javac -encoding UTF-8 -d $dir src/Link.java src/Mobile.java DirectTest.java
if($LASTEXITCODE){throw "mobile test compile failed"}
Push-Location $dir
try {
    & .\DesktopTest.exe
    if($LASTEXITCODE){throw "desktop test failed"}
    $env:LITEDROP_TEST_PASS=[guid]::NewGuid().ToString("N")
    foreach($label in 'phone','tablet'){
        keytool -genkeypair -alias $label -keystore "$label.p12" -storetype PKCS12 -keyalg EC -groupname secp256r1 -validity 2 -dname "CN=$label" -storepass:env LITEDROP_TEST_PASS
        if($LASTEXITCODE){throw "test certificate creation failed"}
    }
    java app.litedrop.DirectTest
    if($LASTEXITCODE){throw "direct transfer test failed"}
} finally {
    Remove-Item Env:LITEDROP_TEST_PASS -ErrorAction SilentlyContinue
    Pop-Location
}
