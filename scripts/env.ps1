# FileVista Environment Setup (JDK 21 + Android SDK tools)
$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"
$sdkPlatformTools = "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools"
$sdkEmulator = "C:\Users\s0764\AppData\Local\Android\Sdk\emulator"

$pathEntries = @("$env:JAVA_HOME\bin", $sdkPlatformTools, $sdkEmulator)
foreach ($entry in $pathEntries) {
    if ($env:PATH -notlike "*$entry*") {
        $env:PATH = "$entry;$env:PATH"
    }
}

$env:FILEVISTA_PACKAGE = "com.filevista.app.debug"
$FileVistaPackage = "com.filevista.app.debug"
