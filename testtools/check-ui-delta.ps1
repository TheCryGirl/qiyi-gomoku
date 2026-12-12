# UI-20261012 round3 delta check: only the four sealed chains.
# No new deps: PowerShell parses XML/source + WCAG contrast math.
param(
    [string]$LogPath = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root 'app\src\main\res'
$src = Join-Path $root 'app\src\main\java\com\qiyi\board\MainActivity.java'
$script:lines = New-Object System.Collections.ArrayList
$script:fail = 0
$script:pass = 0
if ($LogPath -eq '') { $LogPath = Join-Path $root 'build-logs\ui-20261012-r3\ui-delta-check.log' }
$logDir = Split-Path -Parent $LogPath
if (-not (Test-Path $logDir)) { New-Item -ItemType Directory -Force -Path $logDir | Out-Null }

function Add-Line([string]$s) { $script:lines.Add($s) | Out-Null }
function Check([string]$name, [bool]$ok, [string]$detail) {
    if ($ok) { $script:pass++ ; Add-Line ('PASS  ' + $name + '  ' + $detail) }
    else { $script:fail++ ; Add-Line ('FAIL  ' + $name + '  ' + $detail) }
}
function Read-Text([string]$path) { return [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8) }
function Get-Colors {
    $xml = Read-Text (Join-Path $res 'values\colors.xml')
    $map = @{}
    foreach ($m in [regex]::Matches($xml, '<color\s+name="([^"]+)">\s*#([0-9A-Fa-f]{6,8})\s*</color>')) {
        $hex = $m.Groups[2].Value
        if ($hex.Length -eq 6) { $hex = 'FF' + $hex }
        $map[$m.Groups[1].Value] = $hex.ToUpper()
    }
    return $map
}
function Channel([double]$c) {
    if ($c -le 0.03928) { return $c / 12.92 }
    return [Math]::Pow(($c + 0.055) / 1.055, 2.4)
}
function Get-Luminance([string]$hex) {
    $r = Channel ([Convert]::ToInt32($hex.Substring(2, 2), 16) / 255.0)
    $g = Channel ([Convert]::ToInt32($hex.Substring(4, 2), 16) / 255.0)
    $b = Channel ([Convert]::ToInt32($hex.Substring(6, 2), 16) / 255.0)
    return 0.2126 * $r + 0.7152 * $g + 0.0722 * $b
}
function Get-Contrast([string]$fg, [string]$bg) {
    $l1 = Get-Luminance $fg
    $l2 = Get-Luminance $bg
    $hi = [Math]::Max($l1, $l2)
    $lo = [Math]::Min($l1, $l2)
    return ($hi + 0.05) / ($lo + 0.05)
}
function Get-DrawableColor([string]$file, [string]$stateMarker) {
    $xml = Read-Text (Join-Path $res ('drawable\' + $file))
    $idx = 0
    if ($stateMarker -ne '') {
        $idx = $xml.IndexOf($stateMarker)
        if ($idx -lt 0) { return $null }
    }
    $end = $xml.IndexOf('</item>', $idx)
    if ($end -lt 0) { $end = $xml.Length }
    $block = $xml.Substring($idx, $end - $idx)
    $m = [regex]::Match($block, 'android:color="@color/([a-zA-Z0-9_]+)"')
    if (-not $m.Success) { return $null }
    return $m.Groups[1].Value
}
function Get-MethodBody([string]$source, [string]$signature) {
    $i = $source.IndexOf($signature)
    if ($i -lt 0) { return '' }
    $e = $source.IndexOf([string]([char]10) + '    }', $i)
    if ($e -lt 0) { $e = $source.Length }
    return $source.Substring($i, $e - $i)
}

$colors = Get-Colors
$main = Read-Text $src
$styles = Read-Text (Join-Path $res 'values\styles.xml')
Add-Line '== UI-20261012 r3 delta check =='
Add-Line ('time: ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
Add-Line ''

$refreshBody = Get-MethodBody $main 'private void refreshPaletteSelection()'
$styleBody = Get-MethodBody $main 'private void stylePaletteButton('
$swapBody = Get-MethodBody $main 'private void onSwapSide()'

Check 'C1-a palette refresh switches text color by active' ($refreshBody -match 'active\s*\?\s*R\.color\.btn_primary_text\s*:\s*R\.color\.btn_text') 'active ? btn_primary_text : btn_text'
Check 'C1-b background and text switch together' (($refreshBody -match 'bg_button_selected') -and ($refreshBody -match 'setTextColor')) 'same method switches both'
Check 'C2-a stylePaletteButton clears backgroundTintList' ($styleBody -match 'setBackgroundTintList\(null\)') 'setBackgroundTintList(null)'
Check 'C2-b refresh also clears tint' ($refreshBody -match 'setBackgroundTintList\(null\)') 'tint cleared on state change'

# Resolve each style's own text selector; a dark submit button and a red stop button need different foregrounds.
function TextSelector([string]$styleName) {
    [xml]$xml = $styles
    $node = $xml.SelectSingleNode("/resources/style[@name='$styleName']/item[@name='android:textColor']")
    if (!$node -or !$node.InnerText.StartsWith('@color/')) { throw "Missing text color for $styleName" }
    return $node.InnerText.Substring(7)
}
function TextFor([string]$selector, [bool]$enabled) {
    [xml]$xml = Read-Text (Join-Path $res ('color\' + $selector + '.xml'))
    $ns = 'http://schemas.android.com/apk/res/android'
    foreach ($item in $xml.selector.item) {
        $state = $item.GetAttribute('state_enabled', $ns)
        if ($state -eq '' -or ($state -eq 'true') -eq $enabled) {
            return $item.GetAttribute('color', $ns).Substring(7)
        }
    }
    throw "Missing state in $selector"
}
$normal = TextSelector 'QiYiButton'; $primary = TextSelector 'QiYiButton.Primary'; $stop = TextSelector 'QiYiButton.Stop'
$selNormal = Read-Text (Join-Path $res 'color\btn_text_selector.xml')
$selOnDark = Read-Text (Join-Path $res 'color\btn_text_on_dark_selector.xml')
Check 'C3-a QiYiButton uses btn_text_selector' ($styles -match 'name="QiYiButton"[\s\S]*?btn_text_selector') 'styles.xml'
Check 'C3-b primary and stop use readable enabled text' (((TextFor $primary $true) -eq 'btn_primary_text') -and ((TextFor $stop $true) -eq 'btn_stop_text')) 'resolve style -> selector -> foreground'
Check 'C3-c both selectors use disabled text color' (($selNormal -match 'state_enabled="false"\s+android:color="@color/btn_disabled_text"') -and ($selOnDark -match 'state_enabled="false"\s+android:color="@color/btn_disabled_text"')) 'disabled -> btn_disabled_text'

$pairs = @(
    @('normal pressed', (Get-DrawableColor 'bg_button.xml' 'state_pressed'), (TextFor $normal $true)),
    @('normal enabled', (Get-DrawableColor 'bg_button.xml' '<item>'), (TextFor $normal $true)),
    @('normal disabled', (Get-DrawableColor 'bg_button.xml' 'state_enabled="false"'), (TextFor $normal $false)),
    @('analyze pressed', (Get-DrawableColor 'bg_button_primary.xml' 'state_pressed'), (TextFor $primary $true)),
    @('analyze enabled', (Get-DrawableColor 'bg_button_primary.xml' '<item>'), (TextFor $primary $true)),
    @('analyze disabled', (Get-DrawableColor 'bg_button_primary.xml' 'state_enabled="false"'), (TextFor $primary $false)),
    @('stop pressed', (Get-DrawableColor 'bg_button_stop.xml' 'state_pressed'), (TextFor $stop $true)),
    @('stop enabled', (Get-DrawableColor 'bg_button_stop.xml' '<item>'), (TextFor $stop $true)),
    @('stop disabled', (Get-DrawableColor 'bg_button_stop.xml' 'state_enabled="false"'), (TextFor $stop $false)),
    @('palette selected', 'btn_primary_fill', 'btn_primary_text'),
    @('palette idle', 'btn_fill', 'btn_text')
)
foreach ($p in $pairs) {
    $bgName = $p[1]
    $fgName = $p[2]
    if ($null -eq $bgName -or -not $colors.ContainsKey($bgName) -or -not $colors.ContainsKey($fgName)) {
        Check ('C3 contrast ' + $p[0]) $false ('unresolved bg=' + $bgName + ' fg=' + $fgName)
        continue
    }
    $ratio = Get-Contrast $colors[$fgName] $colors[$bgName]
    Check ('C3 contrast ' + $p[0]) ($ratio -ge 4.5) ('{0} vs {1} = {2:N2}' -f $colors[$fgName], $colors[$bgName], $ratio)
}

Check 'C4-a side change refreshes highlights' ($swapBody -match 'syncHighlights\(\)') 'accepted change refreshes highlights'
Check 'C4-b side change requires explicit editing mode' ($swapBody -match '(?s)if \(!allowBoardEditing\(\)\) return;.*setSideToMove') 'refusal occurs before side change'
Check 'C4-c changed side invalidates analysis' (($swapBody -match 'arrows\.clear\(\)') -and ($swapBody -match 'stopRunningSearch\(\)')) 'old analysis discarded on changed board'
[xml]$layout = Read-Text (Join-Path $res 'layout/activity_main.xml')
$ns = 'http://schemas.android.com/apk/res/android'
$bar = $layout.SelectNodes('//LinearLayout') | Where-Object { @($_.SelectNodes('Button') | Where-Object {$_.GetAttribute('id',$ns) -eq '@+id/btn_flip'}).Count -eq 1 }
$ids = @($bar.SelectNodes('Button') | ForEach-Object { $_.GetAttribute('id',$ns) }) -join ','
Check 'Classic toolbar order' ($ids -eq '@+id/btn_undo,@+id/btn_flip,@+id/btn_palette_toggle,@+id/btn_history') $ids
$actions = $layout.SelectNodes('//LinearLayout') | Where-Object { @($_.SelectNodes('Button') | Where-Object {$_.GetAttribute('id',$ns) -eq '@+id/btn_analyze'}).Count -eq 1 }
$actionIds = @($actions.SelectNodes('Button') | ForEach-Object { $_.GetAttribute('id',$ns) }) -join ','
Check 'Bottom search controls' ($actionIds -eq '@+id/btn_follow,@+id/btn_analyze') $actionIds
foreach ($control in 'btn_theme','btn_toggle_result','scroll_result','btn_history','btn_follow','text_summary') {
    Check "Review control $control" ($layout.OuterXml.Contains("@+id/$control") -and $main.Contains("R.id.$control")) 'layout and binding'
}
Check 'Theme in place' ($main.Contains('putBoolean("dark"') -and $main -notmatch '\brecreate\(') 'persistent without recreate'
foreach ($entry in 'private void togglePalette()', 'private boolean allowBoardEditing()', 'private void installStopFollowButton()') {
    Check "Gate unfinished openings $entry" ((Get-MethodBody $main $entry).Contains('openingFlow.openingInProgress()')) 'includes RIF white fourth'
}
Check 'Protect malformed opening state' ((Get-MethodBody $main 'private void restoreState()').Contains('recoverLegacyRif(') -and (Get-MethodBody $main 'private void persistBoard()') -match '(?s)if \(protectArchive\) return;.*saveOpeningState') 'never overwrite invalid state on pause'
foreach ($entry in 'private void onClear()', 'private void onReset()', 'private void showSettingsDialog()') {
    Check "Consistent reset $entry" ((Get-MethodBody $main $entry).Contains('resetGomokuPosition()')) 'common setup exit for tournament resets'
}
Check 'Tournament reset closes palette' ((Get-MethodBody $main 'private void resetGomokuPosition()') -match '(?s)openingMode.hasOpening\(\).*restartOpening\(\).*setPaletteExpanded\(false\)') 'no stale setup controls'
Check 'Tournament clear warning' ((Get-MethodBody $main 'private void onClear()') -match '(?s)openingMode.hasOpening\(\).*不可撤销') 'explicit loss of opening history'
Check 'Restored tournament in rule mode' ((Get-MethodBody $main 'private void restoreState()') -match 'openingFlow.openingInProgress\(\) \? PlayMode.RULE_BASED') 'reject old free setup during opening'
Check 'Single vertical scroll owner' ($layout.SelectNodes('//ScrollView//ScrollView').Count -eq 0) 'large text and review share a viewport'
Check 'Review does not restart analysis' ((Get-MethodBody $main 'private void toggleResultPanel()') -notmatch 'startSearch|stopRunningSearch|onAnalyze') 'presentation only'
Check 'Manual vs continuous analysis' ($main.Contains('startManual(position, continuous &&') -and $main.Contains('startSearch(true, true)') -and $main.Contains('startSearch(manual, false)')) 'independent inputs'
Check 'Discard late callbacks' (([regex]::Matches($main,'isStale\(token, requestToken\)').Count -ge 2) -and (Get-MethodBody $main 'private void onStopSearch()') -match '(?s)requestToken\+\+;.*token\.stop\(') 'invalidate before cancellation and guard both UI callbacks'
Check 'Opening markers' ($main.Contains('openingFlow.pendingOffers()') -and $main.Contains('setOpeningOffers(')) 'pending offers are not stones'
Check 'Flip only changes the view' ($main -match 'btn_flip\)\.setOnClickListener\(v -> boardView\.setFlipped\(!boardView\.isFlipped\(\)\)\);') 'no search or board mutation'
$toggle = Get-MethodBody $main 'private void togglePalette()'
Check 'Setup button enters free setup' ($toggle -match 'applyPlayMode\(PlayMode\.FREE_SETUP\)' -and $toggle -match 'applyPlayMode\(PlayMode\.RULE_BASED\)') 'one tap enters setup, the next returns to play'

Add-Line ''
Add-Line ('checks : ' + ($script:pass + $script:fail))
Add-Line ('passed : ' + $script:pass)
Add-Line ('failed : ' + $script:fail)
if ($script:fail -eq 0) { Add-Line 'RESULT: PASS' } else { Add-Line 'RESULT: FAIL' }

$text = ($script:lines -join [string]([char]13) + [string]([char]10)) + [string]([char]13) + [string]([char]10)
[System.IO.File]::WriteAllText($LogPath, $text, (New-Object System.Text.UTF8Encoding($false)))
Write-Host $text
if ($script:fail -ne 0) { exit 1 }
