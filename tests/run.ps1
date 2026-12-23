# Reproduce a run with the printed -Seed, -Cases and -Steps.
param(
    [long]$Seed = 20261222,
    [ValidateRange(1, 1000000)][int]$Cases = 12000,
    [ValidateRange(4, 4096)][int]$Steps = 64
)
$ErrorActionPreference = "Stop"
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$api = Join-Path $sdk "platforms\android-36\android.jar"
if (-not (Test-Path -LiteralPath $api)) { throw "Android SDK platform 36 not found" }
$project = Split-Path -Parent $PSScriptRoot
$source = Join-Path $project 'app\src\main\java\cn\smallcircle\recorder'
$origin = @(
    'FaceBubble.java', 'CameraGroup.java', 'HoldGesture.java', 'BeautyFilter.java',
    'BeautySettings.java', 'FaceGeometry.java', 'VideoQuality.java', 'PrivacyNotice.java'
) | ForEach-Object { Join-Path $source $_ }
$unitTests = 'MovementTest.java','FaceGeometryTest.java','VideoQualityTest.java','PrivacyNoticeTest.java' | ForEach-Object { Join-Path $PSScriptRoot $_ }
$code = Get-ChildItem -LiteralPath "$PSScriptRoot\mocks" -Filter '*.java' | ForEach-Object {$_.FullName}
$root = (Resolve-Path -LiteralPath $PSScriptRoot).ProviderPath
$run = Join-Path $root ('.run-' + [guid]::NewGuid().ToString('N'))
$classes = Join-Path $run 'main'
$mocks = Join-Path $run 'mocks'
$timer = [System.Diagnostics.Stopwatch]::StartNew()
New-Item -ItemType Directory -Path $run | Out-Null
try {
    New-Item -ItemType Directory -Path $classes,$mocks | Out-Null
    # The JVM exercises settings and geometry without starting a camera or detector.
    # The tracker fixture is never compiled into the Android app.
    javac -encoding UTF-8 -classpath $api -d $classes $origin "$PSScriptRoot\fixtures\FaceTracker.java" $unitTests
    if ($LASTEXITCODE -ne 0) {throw 'Compilation failed'}
    javac -encoding UTF-8 -classpath "$classes;$api" -d $mocks $code
    if ($LASTEXITCODE -ne 0) {throw 'Mock compilation failed'}
    java -ea -cp "$classes;$api" cn.smallcircle.recorder.MovementTest
    if ($LASTEXITCODE -ne 0) {throw 'Size or bounds test failed'}
    java -ea -cp $classes cn.smallcircle.recorder.FaceGeometryTest
    if ($LASTEXITCODE -ne 0) {throw 'Face geometry test failed'}
    java -ea -cp $classes cn.smallcircle.recorder.VideoQualityTest
    if ($LASTEXITCODE -ne 0) {throw 'Video quality test failed'}
    java -ea -cp $classes cn.smallcircle.recorder.PrivacyNoticeTest
    if ($LASTEXITCODE -ne 0) {throw 'Privacy notice test failed'}
    java -ea -cp "$mocks;$classes;$api" cn.smallcircle.recorder.PositionTest
    if ($LASTEXITCODE -ne 0) {throw 'Position test failed'}
    java -ea -cp "$mocks;$classes;$api" cn.smallcircle.recorder.ControlsTest
    if ($LASTEXITCODE -ne 0) {throw 'Camera group or gestures failed'}
    java -ea -cp "$mocks;$classes;$api" cn.smallcircle.recorder.BeautyTest
    if ($LASTEXITCODE -ne 0) {throw 'Front camera beauty routing failed'}
    java -ea -Xmx128m -cp "$mocks;$classes;$api" cn.smallcircle.recorder.DragStressTest $Seed $Cases $Steps
    if ($LASTEXITCODE -ne 0) {throw "Stress test failed. Re-run with -Seed $Seed -Cases $Cases -Steps $Steps"}
    Write-Output ('Compile and test time: {0:F3}s' -f $timer.Elapsed.TotalSeconds)
} finally {
    # Delete only the current run's freshly created directory below this tests folder.
    $resolved = (Resolve-Path -LiteralPath $run).ProviderPath
    if ($resolved -ne $run -or (Split-Path -Parent $resolved) -ne $root -or
        (Split-Path -Leaf $resolved) -notmatch '^\.run-[a-f0-9]{32}$') {throw 'Unexpected test output path'}
    Remove-Item -LiteralPath $resolved -Recurse -Force
}
