package org.rescue.desktop;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

record Location(double latitude, double longitude) {
    Location {
        if (!Double.isFinite(latitude) || Math.abs(latitude)>90 || !Double.isFinite(longitude) || Math.abs(longitude)>180)
            throw new PortalClient.Failure("badLocation");
    }

    double distanceKm(double lat, double lon) {
        double a = Math.pow(Math.sin(Math.toRadians(lat-latitude)/2),2)
                + Math.cos(Math.toRadians(latitude))*Math.cos(Math.toRadians(lat))
                * Math.pow(Math.sin(Math.toRadians(lon-longitude)/2),2);
        return 12742 * Math.asin(Math.sqrt(Math.clamp(a,0,1)));
    }

    static Location device() throws Exception {
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows"))
            throw new PortalClient.Failure("gpsUnavailable");
        String script = """
            $ErrorActionPreference = 'Stop'
            $found = $null
            try {
                Add-Type -AssemblyName System.Runtime.WindowsRuntime
                $null = [Windows.Devices.Geolocation.Geolocator,Windows.Devices.Geolocation,ContentType=WindowsRuntime]
                $asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                    $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and $_.GetParameters().Count -eq 1 -and
                    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
                })[0].MakeGenericMethod([Windows.Devices.Geolocation.Geoposition])
                $geo = New-Object Windows.Devices.Geolocation.Geolocator
                $task = $asTask.Invoke($null, @($geo.GetGeopositionAsync([TimeSpan]::FromSeconds(60), [TimeSpan]::FromSeconds(10))))
                if ($task.Wait(12000)) {
                    $coord = $task.Result.Coordinate.Point.Position
                    $found = '{0} {1}' -f $coord.Latitude.ToString('R',[CultureInfo]::InvariantCulture), $coord.Longitude.ToString('R',[CultureInfo]::InvariantCulture)
                }
            } catch {}
            if (-not $found) {
                Add-Type -AssemblyName System.Device
                $watch = New-Object System.Device.Location.GeoCoordinateWatcher('Default')
                try {
                    $null = $watch.TryStart($false,[TimeSpan]::FromSeconds(10))
                    $deadline = [DateTime]::UtcNow.AddSeconds(5)
                    while ($watch.Position.Location.IsUnknown -and [DateTime]::UtcNow -lt $deadline) {
                        Start-Sleep -Milliseconds 200
                    }
                    $point = $watch.Position.Location
                    if (-not $point.IsUnknown) {
                        $found = '{0} {1}' -f $point.Latitude.ToString('R',[CultureInfo]::InvariantCulture), $point.Longitude.ToString('R',[CultureInfo]::InvariantCulture)
                    }
                } finally { $watch.Dispose() }
            }
            if (-not $found) { exit 1 }
            [Console]::WriteLine($found)
            """;
        Process process = new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",script).start();
        try {
            if (!process.waitFor(20,TimeUnit.SECONDS) || process.exitValue()!=0) throw new PortalClient.Failure("gpsUnavailable");
            return parse(new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8));
        } finally { process.destroyForcibly(); }
    }

    static Location parse(String output) {
        if (output == null || output.isBlank()) throw new PortalClient.Failure("gpsUnavailable");
        String[] parts = output.trim().split("\\s+");
        if (parts.length != 2) throw new PortalClient.Failure("gpsUnavailable");
        try { return new Location(Double.parseDouble(parts[0]), Double.parseDouble(parts[1])); }
        catch (NumberFormatException invalid) { throw new PortalClient.Failure("gpsUnavailable"); }
    }
}
