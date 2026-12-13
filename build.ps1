param([string]$JdkPath = '')

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$cache = Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1'

function Find-Jar([string]$Directory, [string]$Pattern) {
  return Get-ChildItem -LiteralPath $Directory -Recurse -File -Filter $Pattern -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notlike '*-sources.jar' -and $_.Name -notlike '*-javadoc.jar' } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
}

function Require-Jar([string]$Directory, [string]$Pattern, [string]$Label) {
  $jar = Find-Jar $Directory $Pattern
  if($null -eq $jar) {
    throw "Required jar not found: $Label ($Pattern under $Directory)"
  }
  return $jar
}

$paper = Require-Jar (Join-Path $cache 'io.papermc.paper\paper-api') 'paper-api-1.21.11-*.jar' 'paper-api 1.21.11'

$kyoriVersion = '4.26.1'
$adventureApi = Require-Jar (Join-Path $cache "net.kyori\adventure-api\$kyoriVersion") 'adventure-api-*.jar' 'adventure-api'
$adventureKey = Require-Jar (Join-Path $cache "net.kyori\adventure-key\$kyoriVersion") 'adventure-key-*.jar' 'adventure-key'
$legacy = Require-Jar (Join-Path $cache "net.kyori\adventure-text-serializer-legacy\$kyoriVersion") 'adventure-text-serializer-legacy-*.jar' 'adventure-text-serializer-legacy'
$plain = Require-Jar (Join-Path $cache "net.kyori\adventure-text-serializer-plain\$kyoriVersion") 'adventure-text-serializer-plain-*.jar' 'adventure-text-serializer-plain'
$miniMessage = Require-Jar (Join-Path $cache "net.kyori\adventure-text-minimessage\$kyoriVersion") 'adventure-text-minimessage-*.jar' 'adventure-text-minimessage'
$examination = Find-Jar (Join-Path $cache 'net.kyori\examination-api') 'examination-api-*.jar'
$annotations = Require-Jar (Join-Path $cache 'org.jetbrains\annotations') 'annotations-*.jar' 'annotations'
$guava = Require-Jar (Join-Path $cache 'com.google.guava\guava') 'guava-*.jar' 'guava'
$bungeeChat = Require-Jar (Join-Path $cache 'net.md-5\bungeecord-chat') 'bungeecord-chat-1.21-*.jar' 'bungeecord-chat'

# JDK lookup: -JdkPath, then JAVA_HOME, then the usual install folders.
$jdkHome = $null
$candidates = @($JdkPath, $env:JAVA_HOME, 'C:\Program Files (x86)\Java\jdk-25.0.4+7')
foreach($candidate in $candidates) {
  if($candidate -and (Test-Path -LiteralPath (Join-Path $candidate 'bin\javac.exe'))) { $jdkHome = $candidate; break }
}
if($null -eq $jdkHome) {
  foreach($base in @('C:\Program Files\Eclipse Adoptium', 'C:\Program Files\Java', 'C:\Program Files (x86)\Java')) {
    $found = Get-ChildItem -LiteralPath $base -Directory -ErrorAction SilentlyContinue |
      Where-Object { $_.Name -like 'jdk-2*' -and (Test-Path (Join-Path $_.FullName 'bin\javac.exe')) } |
      Sort-Object Name -Descending | Select-Object -First 1
    if($found) { $jdkHome = $found.FullName; break }
  }
}
if($null -eq $jdkHome) {
  throw 'JDK not found. Run: .\build.ps1 -JdkPath "C:\path\to\jdk"'
}

$javac = Join-Path $jdkHome 'bin\javac.exe'
$jarTool = Join-Path $jdkHome 'bin\jar.exe'

$build = Join-Path $root 'build\classes'
$output = Join-Path $root 'QQPotions.jar'

Remove-Item -LiteralPath $build -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Path $build | Out-Null

$classpathParts = @(
  $paper.FullName,
  $adventureApi.FullName,
  $adventureKey.FullName,
  $legacy.FullName,
  $plain.FullName,
  $miniMessage.FullName,
  $annotations.FullName,
  $guava.FullName,
  $bungeeChat.FullName
)
if($null -ne $examination) { $classpathParts += $examination.FullName }
$classpath = $classpathParts -join ';'

$sources = Get-ChildItem -LiteralPath (Join-Path $root 'src\main\java') -Recurse -File -Filter '*.java' |
  Select-Object -ExpandProperty FullName

if($sources.Count -eq 0) {
  throw 'No Java sources found.'
}

& $javac --release 21 -proc:none -encoding UTF-8 -cp $classpath -d $build $sources
if($LASTEXITCODE -ne 0) {
  throw "javac failed with exit code $LASTEXITCODE"
}

Copy-Item -LiteralPath (Join-Path $root 'src\main\resources\plugin.yml') -Destination (Join-Path $build 'plugin.yml') -Force
Copy-Item -LiteralPath (Join-Path $root 'src\main\resources\config.yml') -Destination (Join-Path $build 'config.yml') -Force

Remove-Item -LiteralPath $output -Force -ErrorAction SilentlyContinue
& $jarTool cf $output -C $build .
if($LASTEXITCODE -ne 0) {
  throw "jar failed with exit code $LASTEXITCODE"
}

Write-Host "Built: $output"
