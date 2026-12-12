# Full-project javac check (all app sources, including Android-dependent classes).
# Mirrors the Gradle compile classpath: android.jar + generated R.jar + every AAR
# classes.jar found in the Gradle transform cache.
#
# Run through a clean child PowerShell that has cleared the duplicated proxy env
# vars, otherwise Start-Process fails with
#   "Item has already been added. Key in dictionary: 'HTTP_PROXY'".

param(
    [string]$ProjectRoot = '',
    [string]$WorkDir = 'C:\qiyi-full-javac',
    [string]$CachesDir = ''
)

$ErrorActionPreference = 'Stop'

# 依赖 jar / AAR 都从 Gradle 缓存里取。默认拿当前用户主目录下的 .gradle\caches；
# 也允许用 -CachesDir 显式指定（注意别和 $gradleCaches 同名：PowerShell 变量名大小写不敏感）。
$userHome = $env:USERPROFILE
if ([string]::IsNullOrWhiteSpace($userHome)) { $userHome = [System.Environment]::GetFolderPath('UserProfile') }
if ([string]::IsNullOrWhiteSpace($CachesDir)) {
    $gradleCaches = Join-Path $userHome '.gradle\caches'
} else {
    $gradleCaches = $CachesDir
}

if ($ProjectRoot -eq '') {
    $ProjectRoot = Split-Path -Parent $PSScriptRoot
}

$env04 = Get-ChildItem -Directory (Split-Path -Parent $ProjectRoot) -Filter '04_*' | Select-Object -First 1
$androidEnv = Get-ChildItem -Directory $env04.FullName -Filter 'Android_*' | Select-Object -First 1
$jdk = Join-Path $androidEnv.FullName 'android-env\jdk17\jdk-17.0.20.1+1'
$javac = Join-Path $jdk 'bin\javac.exe'
$androidJar = Join-Path $androidEnv.FullName 'android-env\sdk\platforms\android-35\android.jar'

$rjar = (Get-ChildItem (Join-Path $ProjectRoot 'app\build\intermediates\compile_and_runtime_not_namespaced_r_class_jar') -Recurse -Filter 'R.jar' | Select-Object -First 1).FullName
$transforms = Join-Path (Join-Path $gradleCaches '8.11.1') 'transforms'
$aars = @(Get-ChildItem $transforms -Recurse -Filter 'classes.jar' -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName)

# 一些依赖是普通 jar（非 AAR），例如 androidx.annotation:annotation-jvm，必须一并补进 classpath。
# AndroidX 的 jar 存放在 transforms\<hash>\transformed\<name>\jars\classes.jar，
# 但 androidx.annotation 这类没有 AAR 包装，只以普通 jar 落在 modules-2 下。
$modules = [System.IO.Path]::Combine($gradleCaches, 'modules-2', 'files-2.1')
$plainJars = @()
if (-not [string]::IsNullOrWhiteSpace($modules)) {
    $plainJars = @(Get-ChildItem -LiteralPath $modules -Recurse -File -Filter '*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' -and -not ($_.Name -eq 'classes.jar') } |
        Select-Object -ExpandProperty FullName)
}

$classesDir = Join-Path $WorkDir 'classes'
$noSourcePath = Join-Path $WorkDir 'nosourcepath'
$argFile = Join-Path $WorkDir 'sources.txt'
$cpArgFile = Join-Path $WorkDir 'classpath.txt'
New-Item -ItemType Directory -Force -Path $WorkDir | Out-Null
if (Test-Path $classesDir) { Remove-Item -Recurse -Force $classesDir }
New-Item -ItemType Directory -Force -Path $classesDir | Out-Null
New-Item -ItemType Directory -Force -Path $noSourcePath | Out-Null

$srcs = @(Get-ChildItem -Recurse (Join-Path $ProjectRoot 'app\src\main\java') -Filter '*.java' | Select-Object -ExpandProperty FullName)
[System.IO.File]::WriteAllLines($argFile, [string[]]$srcs, [System.Text.Encoding]::Default)

# classpath 有 240+ 个条目，直接放命令行会超过 Windows 的 32K 上限（"The filename or extension is too long"），
# 因此写进 javac 的 @argfile；路径本身含中文，按平台默认编码写，与 sources.txt 一致。
$cp = (@($androidJar, $rjar) + $aars + $plainJars) -join ';'
[System.IO.File]::WriteAllLines($cpArgFile, [string[]]@('-cp', $cp), [System.Text.Encoding]::Default)
$javacArgs = '-encoding UTF-8 -sourcepath "' + $noSourcePath + '" -d "' + $classesDir + '" @' + $cpArgFile + ' @' + $argFile

Write-Host "== qiyi full javac =="
Write-Host ("project     : " + $ProjectRoot)
Write-Host ("sources     : " + $srcs.Count)
Write-Host ("classpath   : android.jar + R.jar + " + $aars.Count + " AAR classes.jar + " + $plainJars.Count + " 依赖 jar")

$proc = Start-Process -FilePath $javac -Wait -PassThru -NoNewWindow -ArgumentList $javacArgs `
    -RedirectStandardOutput (Join-Path $WorkDir 'out.txt') -RedirectStandardError (Join-Path $WorkDir 'err.txt')
Write-Host ("javac exit code: " + $proc.ExitCode)
$out = [System.IO.File]::ReadAllText((Join-Path $WorkDir 'out.txt'), [System.Text.Encoding]::UTF8)
$err = [System.IO.File]::ReadAllText((Join-Path $WorkDir 'err.txt'), [System.Text.Encoding]::UTF8)
if ($out.Trim().Length -gt 0) { Write-Host "--- stdout ---"; Write-Host $out.TrimEnd() }
if ($err.Trim().Length -gt 0) { Write-Host "--- stderr ---"; Write-Host $err.TrimEnd() }
Write-Host ("RESULT: " + $(if ($proc.ExitCode -eq 0) { 'COMPILE OK' } else { 'COMPILE FAILED' }))
exit $proc.ExitCode
