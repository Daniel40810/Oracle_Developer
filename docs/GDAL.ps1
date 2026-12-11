Write-Host "=== GDAL Version ==="
try {
    gdal --version
}
catch {
    Write-Host "gdal nicht gefunden"
}

Write-Host "`n=== GDALINFO Version ==="
try {
    gdalinfo --version
}
catch {
    Write-Host "gdalinfo nicht gefunden"
}

Write-Host "`n=== OCI / GeoRaster Treiber ==="
try {
    gdalinfo --formats | Select-String -Pattern 'OCI|GeoRaster'
}
catch {
    Write-Host "Treiberliste konnte nicht abgefragt werden"
}