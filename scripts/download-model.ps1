<#
Download and install a Vosk model into the project's `model/` folder.

Usage examples:
  # Use default small English model URL
  .\download-model.ps1

  # Provide a custom model URL
  .\download-model.ps1 -ModelUrl "https://example.com/some-vosk-model.zip"

  # Provide explicit destination folder
  .\download-model.ps1 -Destination "C:\full\path\to\model"
#>
param(
    [string]
    $ModelUrl = 'https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip',

    [string]
    $Destination = (Resolve-Path "$PSScriptRoot\..\model" -ErrorAction SilentlyContinue).Path
)

if (-not $Destination) {
    $Destination = Join-Path $PSScriptRoot '..\model'
    $Destination = [System.IO.Path]::GetFullPath($Destination)
}

Write-Host "Destination model folder: $Destination"
Write-Host "Model URL: $ModelUrl"

try {
    # Create destination folder
    if (-not (Test-Path -Path $Destination)) {
        New-Item -ItemType Directory -Path $Destination -Force | Out-Null
    }

    $zipPath = Join-Path $env:TEMP "vosk_model_download.zip"
    $extractTemp = Join-Path $env:TEMP "vosk_model_extract_$(Get-Random)"

    Write-Host "Downloading model..."
    Invoke-WebRequest -Uri $ModelUrl -OutFile $zipPath -UseBasicParsing

    Write-Host "Extracting model to temporary folder..."
    Expand-Archive -Path $zipPath -DestinationPath $extractTemp -Force

    # If the archive extracts into a single folder, move its contents up
    $children = Get-ChildItem -Path $extractTemp
    if ($children.Count -eq 1 -and $children[0].PSIsContainer) {
        $inner = $children[0].FullName
        Write-Host "Detected inner folder: $inner — moving contents to $Destination"
        Get-ChildItem -Path $inner -Force | ForEach-Object {
            Move-Item -Path $_.FullName -Destination $Destination -Force
        }
        # remove the now-empty inner folder
        Remove-Item -Path $inner -Recurse -Force
    } else {
        Write-Host "Moving extracted files to $Destination"
        Get-ChildItem -Path $extractTemp -Force | ForEach-Object {
            Move-Item -Path $_.FullName -Destination $Destination -Force
        }
    }

    Write-Host "Cleaning up temporary files..."
    Remove-Item -Path $extractTemp -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item -Path $zipPath -Force -ErrorAction SilentlyContinue

    Write-Host "Model installation complete. Model folder contents:"
    Get-ChildItem -Path $Destination -Depth 1 | ForEach-Object { Write-Host " - $_.Name" }

    Write-Host "Note: Vosk also requires the native library (e.g. libvosk.dll) available on java.library.path or in your PATH. Place the native DLL into the project's 'lib' folder and run with -Djava.library.path=lib or add it to PATH."

} catch {
    Write-Error "Failed: $_"
    exit 1
}
