# Builds libchewing's v4 dictionaries on Windows. CMake's generated .bat files lose the
# Chinese file names under a non-UTF-8 code page, so chewing-cli is called from here.
# chewing-cli prints harmless warnings on stderr; failures are caught by exit code below
$ErrorActionPreference = 'Continue'
$lib = "$PSScriptRoot\app\src\main\cpp\libs\libchewing"
$cli = "$lib\build\chewing-cli.exe"
$src = "$lib\data\dict\chewing_v4"
$out = "$lib\build\data\dict\chewing_v4"
$misc = "$lib\build\data\misc"
New-Item -ItemType Directory -Force $out, $misc | Out-Null

# bare file names, run from the dictionary folder: full paths make the command line too long
Set-Location "$src\dictionary"
$records = Get-ChildItem -Filter *.rec | ForEach-Object Name
& $cli dict create-string-table -o "$out\static_words.bin" @records
if ($LASTEXITCODE) { throw 'static_words.bin failed' }
& $cli dict create-static-dict -o "$out\static_dict.bin" @records
if ($LASTEXITCODE) { throw 'static_dict.bin failed' }
& $cli lm compile "$src\static_lm.arpa" "$out\static_words.bin" "$out\static_lm.bin"
if ($LASTEXITCODE) { throw 'static_lm.bin failed' }
Copy-Item "$lib\data\misc\swkb.dat", "$lib\data\misc\symbols.dat" $misc
Get-ChildItem $out, $misc | Select-Object Name, Length
