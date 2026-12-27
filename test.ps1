Set-Location $PSScriptRoot
& C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe /nologo /out:Check.exe Test.cs src\Server.cs
if($LASTEXITCODE){throw "C# test compile failed"}
javac -encoding UTF-8 -d . src/Link.java Test.java
if($LASTEXITCODE){throw "Java test compile failed"}
java app.litedrop.Test
if($LASTEXITCODE){throw "Test failed"}
