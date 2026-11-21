param([Parameter(Mandatory = $true)][string]$Msi)
# Makes the MSI built by jpackage replace the installed Paperclip instead of installing next to it.
#
# jpackage's MSI finds the installed versions (FindRelatedProducts, same UpgradeCode) and then
# its own custom action JpFindRelatedProductsEx clears what was found (JP_UPGRADABLE_FOUND,
# MIGRATE: seen in an msiexec /l*v log), so RemoveExistingProducts removes nothing and every
# version stays installed side by side. RemoveExistingProducts is also sequenced before
# InstallValidate, where Windows Installer doesn't allow it. This script, run on every built MSI:
# - drops JpFindRelatedProducts: the standard FindRelatedProducts result is used;
# - moves RemoveExistingProducts between InstallValidate and InstallInitialize: older versions
#   are uninstalled first, then the new one is installed (the archive in %LOCALAPPDATA% stays);
# - makes a newer installed version only detected, and stops the install with a message:
#   an older MSI never replaces a newer app.
$ErrorActionPreference = 'Stop'
$installer = New-Object -ComObject WindowsInstaller.Installer

function Invoke-Member($target, $name, $kind, $arguments) {
    $target.GetType().InvokeMember($name, $kind, $null, $target, $arguments)
}

# 1 = msiOpenDatabaseModeTransact: changes are written by Commit
$db = Invoke-Member $installer 'OpenDatabase' 'InvokeMethod' @($Msi, 1)

function Invoke-Sql($sql) {
    try {
        $view = Invoke-Member $db 'OpenView' 'InvokeMethod' @($sql)
        Invoke-Member $view 'Execute' 'InvokeMethod' $null | Out-Null
        Invoke-Member $view 'Close' 'InvokeMethod' $null | Out-Null
    } catch {
        throw "MSI query failed: $sql"
    }
}

function Get-Value($sql) {
    $view = Invoke-Member $db 'OpenView' 'InvokeMethod' @($sql)
    Invoke-Member $view 'Execute' 'InvokeMethod' $null | Out-Null
    $record = Invoke-Member $view 'Fetch' 'InvokeMethod' $null
    $value = if ($record) { $record.GetType().InvokeMember('StringData', 'GetProperty', $null, $record, 1) } else { $null }
    Invoke-Member $view 'Close' 'InvokeMethod' $null | Out-Null
    $value
}

function Get-Count($sql) {
    $view = Invoke-Member $db 'OpenView' 'InvokeMethod' @($sql)
    Invoke-Member $view 'Execute' 'InvokeMethod' $null | Out-Null
    $n = 0
    while (Invoke-Member $view 'Fetch' 'InvokeMethod' $null) { $n++ }
    Invoke-Member $view 'Close' 'InvokeMethod' $null | Out-Null
    $n
}

foreach ($table in 'InstallExecuteSequence', 'InstallUISequence') {
    Invoke-Sql "DELETE FROM $table WHERE Action='JpFindRelatedProducts'"
}
Invoke-Sql "UPDATE InstallExecuteSequence SET Sequence=1450 WHERE Action='RemoveExistingProducts'"

# 2 = msidbUpgradeAttributesOnlyDetect: a newer version is found, never removed. Attributes is
# part of the Upgrade table's key, so the row is written again rather than updated
$upgradeCode = Get-Value "SELECT UpgradeCode FROM Upgrade WHERE ActionProperty='JP_DOWNGRADABLE_FOUND'"
$versionMin = Get-Value "SELECT VersionMin FROM Upgrade WHERE ActionProperty='JP_DOWNGRADABLE_FOUND'"
if ($upgradeCode) {
    Invoke-Sql "DELETE FROM Upgrade WHERE ActionProperty='JP_DOWNGRADABLE_FOUND'"
    Invoke-Sql "INSERT INTO Upgrade (UpgradeCode, VersionMin, Attributes, ActionProperty) VALUES ('$upgradeCode', '$versionMin', 2, 'JP_DOWNGRADABLE_FOUND')"
}
if ((Get-Count "SELECT Action FROM CustomAction WHERE Action='PcBlockDowngrade'") -eq 0) {
    # 19 = msidbCustomActionTypeError: ends the install showing Target
    Invoke-Sql "INSERT INTO CustomAction (Action, Type, Source, Target) VALUES ('PcBlockDowngrade', 19, '', 'Una versione piu recente di Paperclip e gia installata.')"
    foreach ($table in 'InstallExecuteSequence', 'InstallUISequence') {
        Invoke-Sql "INSERT INTO $table (Action, Condition, Sequence) VALUES ('PcBlockDowngrade', 'JP_DOWNGRADABLE_FOUND AND NOT Installed', 27)"
    }
}

Invoke-Member $db 'Commit' 'InvokeMethod' $null | Out-Null

# Checked on the result, so a jpackage update that changes the MSI fails the build here
# (on the same handle: COM keeps the file locked until the process ends)
if ((Get-Count "SELECT Action FROM InstallExecuteSequence WHERE Action='JpFindRelatedProducts'") -ne 0) { throw "JpFindRelatedProducts still sequenced" }
if ((Get-Count "SELECT Action FROM InstallExecuteSequence WHERE Action='RemoveExistingProducts' AND Sequence=1450") -ne 1) { throw "RemoveExistingProducts not moved" }
if ((Get-Count "SELECT Action FROM InstallExecuteSequence WHERE Action='InstallValidate' AND Sequence=1400") -ne 1) { throw "InstallValidate is not at 1400" }
if ((Get-Count "SELECT Action FROM InstallExecuteSequence WHERE Action='InstallInitialize' AND Sequence=1500") -ne 1) { throw "InstallInitialize is not at 1500" }
if ((Get-Count "SELECT ActionProperty FROM Upgrade WHERE ActionProperty='JP_UPGRADABLE_FOUND'") -ne 1) { throw "No upgrade row" }
[System.Runtime.InteropServices.Marshal]::ReleaseComObject($db) | Out-Null
"MSI corretto per gli aggiornamenti: $Msi"
