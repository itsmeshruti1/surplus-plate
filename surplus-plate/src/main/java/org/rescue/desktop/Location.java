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
            Add-Type -AssemblyName System.Device
            $watch = New-Object System.Device.Location.GeoCoordinateWatcher('High')
            try {
                $null = $watch.TryStart($false,[TimeSpan]::FromSeconds(12))
                $point = $watch.Position.Location
                if ($point.IsUnknown) { exit 1 }
                [Console]::WriteLine(('{0} {1}' -f $point.Latitude.ToString('R',[CultureInfo]::InvariantCulture), $point.Longitude.ToString('R',[CultureInfo]::InvariantCulture)))
            } finally { $watch.Dispose() }
            """;
        Process process = new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",script).start();
        try {
            if (!process.waitFor(18,TimeUnit.SECONDS) || process.exitValue()!=0) throw new PortalClient.Failure("gpsUnavailable");
            String[] parts = new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8).trim().split("\\s+");
            if(parts.length!=2) throw new PortalClient.Failure("gpsUnavailable");
            return new Location(Double.parseDouble(parts[0]),Double.parseDouble(parts[1]));
        } finally { process.destroyForcibly(); }
    }
}
