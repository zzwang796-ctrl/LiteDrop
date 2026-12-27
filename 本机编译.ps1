$ErrorActionPreference='Stop'
$old=$env:LITEDROP_SIGN_DIR
Push-Location
try{
    $env:LITEDROP_SIGN_DIR=Join-Path (Split-Path -Parent $PSScriptRoot) '安卓签名'
    & "$PSScriptRoot\build.ps1"
}finally{
    Pop-Location
    $env:LITEDROP_SIGN_DIR=$old
}
