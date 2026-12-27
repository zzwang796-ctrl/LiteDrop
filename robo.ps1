$ErrorActionPreference="Stop"
Set-Location "$PSScriptRoot\robo"
New-Item -ItemType Directory -Force com/android/tools | Out-Null
$base=(Get-Location).Path.Replace('\','/')
"android_merged_manifest=../src/AndroidManifest.xml
android_resource_apk=../base.apk
android_custom_package=app.litedrop
android_merged_resources=../src/res
android_merged_assets=../src/assets" | Set-Content -Encoding ascii com/android/tools/test_config.properties
javac -proc:none -encoding UTF-8 -cp ".;lib/*;../classes03;../android-35/android.jar" -d . LayoutTest.java
if($LASTEXITCODE){throw 'compile failed'}
java "--add-opens=java.base/java.io=ALL-UNNAMED" "-Djava.io.tmpdir=$base" "-Drobolectric.offline=true" "-Drobolectric.dependency.dir=$base/android" -cp ".;lib/*;../classes03;android/*;../android-35/android.jar" org.junit.runner.JUnitCore app.litedrop.LayoutTest
if($LASTEXITCODE){throw "Android UI tests failed"}

