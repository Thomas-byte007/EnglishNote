# Run from the signing computer after committing a new versionName and versionCode.
param([Parameter(Mandatory)][string]$Notes)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$repo = 'Thomas-byte007/EnglishNote'
if ((git remote get-url origin) -ne "https://github.com/$repo.git" -or
    (git branch --show-current) -ne 'main' -or (git status --porcelain)) {
    throw 'Expected a clean main branch with the EnglishNote origin.'
}
$properties = Get-Content local.properties -ErrorAction SilentlyContinue
$sdk = $env:ANDROID_HOME
if (!$sdk) { $sdk = ($properties | Where-Object { $_ -match '^sdk.dir=' }) -replace '^sdk.dir=', '' }
$signer = Join-Path $sdk 'build-tools/35.0.0/apksigner.bat'
& ./gradlew.bat testDebugUnitTest assembleRelease
if ($LASTEXITCODE) { throw 'Build failed' }
$output = 'app/build/outputs/apk/release'
$metadata = Get-Content "$output/output-metadata.json" -Raw | ConvertFrom-Json
$version = $metadata.elements[0]
$tag = "v$($version.versionName)"
if ($tag -notmatch '^v\d+\.\d+\.\d+$' -or $metadata.applicationId -ne 'cn.inkleaf.english') {
    throw 'Invalid application ID or version'
}
$apk = Join-Path $output $version.outputFile
$signature = & $signer verify --print-certs $apk
if ($LASTEXITCODE -or !($signature -match 'certificate SHA-256 digest: 657f262c45822911f150fae5b0882adfa7337aac779afb3f5787be18781c4ade')) {
    throw 'Expected the original EnglishNote release certificate'
}
$name = "EnglishNote-$($version.versionName)-$($version.versionCode).apk"
New-Item -ItemType Directory -Path dist -Force | Out-Null
Copy-Item $apk "dist/$name" -Force
$hash = (Get-FileHash $apk).Hash.ToLowerInvariant()
$credential = "protocol=https`nhost=github.com`npath=$repo.git`n`n" | git credential fill
$token = ($credential | Where-Object { $_ -like 'password=*' }) -replace '^password=', ''
if (!$token) { throw 'Sign in with Git Credential Manager first' }
$headers = @{ Authorization = "Bearer $token"; Accept = 'application/vnd.github+json' }
$api = "https://api.github.com/repos/$repo/releases"
$releases = Invoke-RestMethod -Uri $api -Headers $headers
$draft = $releases | Where-Object tag_name -eq $tag
if ($draft -and !$draft.draft -and $draft.target_commitish -ne (git rev-parse HEAD) -and
    (git rev-list -1 $tag) -ne (git rev-parse HEAD)) { throw 'Version already published' }
foreach ($asset in $releases.assets) {
    if ($asset.name -match '^EnglishNote-\d+\.\d+\.\d+-(\d+)\.apk$' -and
        [int]$Matches[1] -ge $version.versionCode -and $asset.name -ne $name) {
        throw 'Increase versionCode before publishing'
    }
}
if (!(git tag --list $tag)) {
    git tag -a $tag -m "EnglishNote $tag"
    if ($LASTEXITCODE) { throw 'Tag creation failed' }
}
if ((git rev-list -1 $tag) -ne (git rev-parse HEAD)) { throw 'Tag points to another commit' }
git push --atomic origin main $tag
if ($LASTEXITCODE) { throw 'Push failed' }
if (!$draft) {
    $body = @{ tag_name = $tag; name = "英语笔记 $tag"; body = $Notes; draft = $true } | ConvertTo-Json
    $draft = Invoke-RestMethod -Method Post -Headers $headers -Uri $api -ContentType 'application/json; charset=utf-8' -Body $body
}
$asset = $draft.assets | Where-Object name -eq $name
if (!$asset) {
    $url = "https://uploads.github.com/repos/$repo/releases/$($draft.id)/assets?name=$name"
    $response = "header = `"Authorization: Bearer $token`"" | curl.exe --config - --http1.1 --fail --silent --show-error --max-time 180 -H 'Expect:' -H 'Content-Type: application/vnd.android.package-archive' --data-binary "@$apk" $url
    if ($LASTEXITCODE) { throw 'GitHub upload failed' }
    $asset = $response | ConvertFrom-Json
}
if ($asset.digest -ne "sha256:$hash" -or $asset.state -ne 'uploaded') { throw 'Upload verification failed' }
if ($draft.draft) {
    $body = @{ draft = $false; make_latest = 'true' } | ConvertTo-Json
    $published = Invoke-RestMethod -Method Patch -Uri "$api/$($draft.id)" -Headers $headers -ContentType 'application/json' -Body $body
} else {
    $published = $draft
}
$published.html_url

# The mirror has its own history and contains only release files.
$mirror = 'git@gitee.com:a-love-letter-in-response/english-note-updates.git'
$folder = (New-Item -ItemType Directory -Path "dist/mirror-$([guid]::NewGuid())").FullName
git clone $mirror $folder
if ($LASTEXITCODE) { throw 'Gitee clone failed' }
git -C $folder checkout -B main
if ($LASTEXITCODE) { throw 'Gitee branch setup failed' }
Copy-Item $apk (Join-Path $folder $name)
$index = @{
    tag_name = $tag
    body = $published.body
    assets = @(@{
        name = $asset.name
        size = $asset.size
        browser_download_url = "https://github.com/$repo/releases/download/$tag/$name"
        digest = $asset.digest
    })
}
$index | ConvertTo-Json -Depth 4 | Set-Content (Join-Path $folder 'latest.json') -Encoding utf8
git -C $folder add -- latest.json $name
if ($LASTEXITCODE) { throw 'Gitee staging failed' }
if (git -C $folder status --porcelain) {
    git -C $folder commit -m "EnglishNote $tag"
    if ($LASTEXITCODE) { throw 'Gitee commit failed' }
    git -C $folder push origin main
    if ($LASTEXITCODE) { throw 'Gitee push failed' }
}
$raw = 'https://gitee.com/a-love-letter-in-response/english-note-updates/raw/main'
$check = Invoke-RestMethod "$raw/latest.json"
if ($check.tag_name -ne $tag) { throw 'Gitee index not yet available' }
$download = Join-Path $folder 'verified.apk'
Invoke-WebRequest "$raw/$name" -OutFile $download
if ((Get-FileHash $download).Hash -ne $hash) { throw 'Gitee download verification failed' }
"$raw/$name"
