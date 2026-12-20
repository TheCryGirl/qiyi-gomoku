param(
    [string]$GameToolsRoot = '',
    [string]$JdkRelative = 'jdk17\jdk-17.0.20.1+1',
    [string]$LogPath = ''
)
# Compile from current sources, not cached app/build classes. No device or network needed.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (!$GameToolsRoot) {
    # 兼容独立检出和 GameTools/棋弈/双端升级/qiyi-*，只查找相邻的离线工具链。
    $candidate = $root
    for ($i = 0; $i -lt 3; $i++) {
        $candidate = Split-Path -Parent $candidate
        if (!$candidate) { break }
        if (Test-Path "$candidate/04_*/Android_*/android-env") {
            $GameToolsRoot = $candidate
            break
        }
    }
    if (!$GameToolsRoot) { throw '找不到现有离线构建环境，请通过 -GameToolsRoot 指定其父目录。' }
}
$env04 = Get-ChildItem $GameToolsRoot -Directory -Filter '04_*' | Select-Object -First 1
$androidEnv = Get-ChildItem $env04.FullName -Directory -Filter 'Android_*' | Select-Object -First 1
$base = Join-Path $androidEnv.FullName 'android-env'
$bin = Join-Path (Join-Path $base $JdkRelative) 'bin'
$cache = Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1'
function Find-TestJar([string]$name, [string]$module) {
    # Gradle can prune old modules after an offline build. Its bundled JUnit 4 jars are the same pinned versions.
    $local = Join-Path $base ("gradle-dist\gradle-8.11.1\lib\" + $name)
    if (Test-Path -LiteralPath $local) { return $local }
    $jar = Get-ChildItem (Join-Path $cache $module) -Recurse -Filter $name -ErrorAction SilentlyContinue | Select-Object -First 1
    if (!$jar) { throw "Offline dependency not found: $name" }
    return $jar.FullName
}
$junit = Find-TestJar 'junit-4.13.2.jar' 'junit\junit\4.13.2'
$hamcrest = Find-TestJar 'hamcrest-core-1.3.jar' 'org.hamcrest\hamcrest-core\1.3'
$cp = "$junit;$hamcrest;$base\sdk\platforms\android-35\android.jar"
$testRoot = Join-Path $root 'app\src\test\java'
$mainRoot = Join-Path $root 'app\src\main\java'
$tests = @(Get-ChildItem $testRoot -File -Recurse -Filter '*Test.java' | Sort-Object FullName)
if (!$tests.Count) { throw 'No JVM test classes discovered.' }
$names = @($tests | ForEach-Object { $_.FullName.Substring($testRoot.Length + 1) -replace '\.java$','' -replace '[\\/]','.' })
$src = @(Get-ChildItem $testRoot,"$PSScriptRoot\src","$PSScriptRoot\shim" -Recurse -File -Filter '*.java' | ForEach-Object FullName)
# Use a new classes directory for every invocation so concurrent runs and deleted tests cannot leak in.
$classes = (New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ('qiyi-jvm-' + [guid]::NewGuid()))).FullName
if (!$LogPath) { $LogPath = Join-Path $root 'build-logs\jvm-tests.log' }
$LogPath = [IO.Path]::GetFullPath($LogPath)
[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($LogPath)) | Out-Null
$log = New-Object System.Text.StringBuilder
function Log-Line($line) { [void]$log.AppendLine([string]$line); Write-Host $line }
try {
    Log-Line "JUnit 4: discovered $($tests.Count) test classes under $testRoot"
    Log-Line ("javac -encoding UTF-8 -sourcepath `"$mainRoot`" -d `"$classes`" -cp `"$cp`" ($($src.Count) test/runner/shim sources)")
    & "$bin\javac.exe" '-J-Dfile.encoding=UTF-8' '-J-Duser.language=en' -encoding UTF-8 -sourcepath $mainRoot -d $classes -cp $cp @src 2>&1 | ForEach-Object { Log-Line $_ }
    $code = $LASTEXITCODE; Log-Line "javac exit: $code"
    if (!$code) {
        Log-Line ("java -cp <classes;dependencies> com.qiyi.board.testrunner.RunTests <root> " + ($names -join ' '))
        & "$bin\java.exe" '-Dfile.encoding=UTF-8' -cp "$classes;$cp" com.qiyi.board.testrunner.RunTests $root @names 2>&1 | ForEach-Object { Log-Line $_ }
        $code = $LASTEXITCODE; Log-Line "JUnit exit: $code"
    }
} finally {
    [IO.File]::WriteAllText($LogPath, $log.ToString(), (New-Object System.Text.UTF8Encoding($false)))
    # Only the unique scratch directory created by this invocation is eligible for cleanup.
    $resolved = (Resolve-Path -LiteralPath $classes).Path
    if ($resolved -eq $classes -and (Split-Path $resolved -Leaf) -match '^qiyi-jvm-[0-9a-f-]{36}$') {
        Add-Type -AssemblyName Microsoft.VisualBasic
        [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteDirectory($resolved, 'OnlyErrorDialogs', 'SendToRecycleBin')
    }
}
exit $code
