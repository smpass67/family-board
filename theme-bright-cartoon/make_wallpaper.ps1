Add-Type -AssemblyName System.Drawing

$W = 1920; $H = 1080
$bmp = New-Object System.Drawing.Bitmap($W, $H, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality

function C($a, $r, $gr, $b) { [System.Drawing.Color]::FromArgb($a, $r, $gr, $b) }
function FillRectGrad($x,$y,$w,$h,$c1,$c2,$angle=90) {
    $rect = New-Object System.Drawing.RectangleF($x,$y,$w,$h)
    $br = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, $c1, $c2, $angle)
    $g.FillRectangle($br, $rect)
    $br.Dispose()
}

# 1. Vibrant daytime sky gradient (rich cerulean top so white clock & pills pop, bright aqua-gold horizon)
$skyPath = New-Object System.Drawing.RectangleF(0, 0, $W, 680)
$skyBr = New-Object System.Drawing.Drawing2D.LinearGradientBrush($skyPath, (C 255 24 128 228), (C 255 128 226 255), 90)
$blend = New-Object System.Drawing.Drawing2D.ColorBlend
$blend.Colors = @((C 255 20 116 218), (C 255 46 168 242), (C 255 126 222 252), (C 255 255 236 178))
$blend.Positions = @(0.0, 0.45, 0.78, 1.0)
$skyBr.InterpolationColors = $blend
$g.FillRectangle($skyBr, $skyPath)
$skyBr.Dispose()

# 2. Radiant cartoon sun (centered in open sky between date and top-right Inputs pill)
$sunX = 955; $sunY = 295
foreach ($ring in @(
    @(310, (C 28 255 245 160)),
    @(225, (C 50 255 238 120)),
    @(155, (C 85 255 228 90)),
    @(102, (C 255 255 218 68)),
    @(80,  (C 255 255 244 150))
)) {
    $rad = $ring[0]; $col = $ring[1]
    $br = New-Object System.Drawing.SolidBrush($col)
    $g.FillEllipse($br, $sunX - $rad, $sunY - $rad, $rad*2, $rad*2)
    $br.Dispose()
}

# Soft playful sunbeams
for ($i = 0; $i -lt 12; $i++) {
    $ang = $i * [Math]::PI / 6.0
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $r1 = 145; $r2 = 520; $da = 0.065
    $pts = @(
        (New-Object System.Drawing.PointF(($sunX + [Math]::Cos($ang - $da)*$r1), ($sunY + [Math]::Sin($ang - $da)*$r1))),
        (New-Object System.Drawing.PointF(($sunX + [Math]::Cos($ang + $da)*$r1), ($sunY + [Math]::Sin($ang + $da)*$r1))),
        (New-Object System.Drawing.PointF(($sunX + [Math]::Cos($ang + $da*1.6)*$r2), ($sunY + [Math]::Sin($ang + $da*1.6)*$r2))),
        (New-Object System.Drawing.PointF(($sunX + [Math]::Cos($ang - $da*1.6)*$r2), ($sunY + [Math]::Sin($ang - $da*1.6)*$r2)))
    )
    $p.AddPolygon($pts)
    $br = New-Object System.Drawing.SolidBrush((C 22 255 248 185))
    $g.FillPath($br, $p)
    $br.Dispose(); $p.Dispose()
}

# 3. Fluffy stylized cartoon clouds
function DrawCloud($cx, $cy, $scale, $alpha=245) {
    $shadow = New-Object System.Drawing.SolidBrush((C ([int]($alpha*0.75)) 195 232 252))
    $white  = New-Object System.Drawing.SolidBrush((C $alpha 255 255 255))
    $puffs = @(
        @(-85, 10, 68, 52), @(-42, -18, 84, 72), @(12, -26, 96, 82), @(62, -6, 76, 62), @(96, 14, 58, 46), @(-65, 22, 195, 38)
    )
    foreach ($pf in $puffs) {
        $g.FillEllipse($shadow, $cx + $pf[0]*$scale, $cy + ($pf[1]+9)*$scale, $pf[2]*$scale, $pf[3]*$scale)
    }
    foreach ($pf in $puffs) {
        $g.FillEllipse($white, $cx + $pf[0]*$scale, $cy + $pf[1]*$scale, $pf[2]*$scale, $pf[3]*$scale)
    }
    $shadow.Dispose(); $white.Dispose()
}
DrawCloud 280 285 1.10 235
DrawCloud 650 225 1.15 240
DrawCloud 1580 295 1.20 235
DrawCloud 460 390 0.70 210
DrawCloud 1310 385 0.78 215

# 4. Cute colourful cartoon hot-air balloons
function DrawBalloon($bx, $by, $s, $cMain, $cStripe, $cHighlight) {
    $penRope = New-Object System.Drawing.Pen((C 220 95 62 42), [float](2*$s))
    $g.DrawLine($penRope, [float]($bx - 12*$s), [float]($by + 38*$s), [float]($bx - 7*$s), [float]($by + 60*$s))
    $g.DrawLine($penRope, [float]($bx + 12*$s), [float]($by + 38*$s), [float]($bx + 7*$s), [float]($by + 60*$s))
    $penRope.Dispose()
    $brBask = New-Object System.Drawing.SolidBrush((C 255 152 94 48))
    $g.FillRectangle($brBask, [float]($bx - 10*$s), [float]($by + 58*$s), [float](20*$s), [float](14*$s))
    $brBask.Dispose()

    $br1 = New-Object System.Drawing.SolidBrush($cMain)
    $br2 = New-Object System.Drawing.SolidBrush($cStripe)
    $br3 = New-Object System.Drawing.SolidBrush($cHighlight)
    $g.FillEllipse($br1, [float]($bx - 36*$s), [float]($by - 42*$s), [float](72*$s), [float](82*$s))
    $g.FillEllipse($br2, [float]($bx - 16*$s), [float]($by - 41*$s), [float](32*$s), [float](80*$s))
    $g.FillEllipse($br3, [float]($bx - 24*$s), [float]($by - 30*$s), [float](12*$s), [float](26*$s))
    $br1.Dispose(); $br2.Dispose(); $br3.Dispose()
}
DrawBalloon 510 280 0.82 (C 255 255 92 102) (C 255 255 212 72) (C 120 255 255 255)
DrawBalloon 1390 315 0.68 (C 255 162 94 255) (C 255 92 224 235) (C 110 255 255 255)
DrawBalloon 1165 345 0.50 (C 255 255 148 56) (C 255 255 245 190) (C 110 255 255 255)

# 5. Distant stylized lavender-teal cartoon mountain range
function DrawMountainRange($pts, $cTop, $cBot) {
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $pf = @()
    foreach ($pt in $pts) { $pf += New-Object System.Drawing.PointF($pt[0], $pt[1]) }
    $path.AddPolygon($pf)
    $rect = New-Object System.Drawing.RectangleF(0, 340, $W, 380)
    $br = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, $cTop, $cBot, 90)
    $g.FillPath($br, $path)
    $br.Dispose(); $path.Dispose()
}
DrawMountainRange @(
    @(0,620),@(0,500),@(190,415),@(380,485),@(590,380),@(810,470),@(1040,395),@(1260,485),@(1510,375),@(1760,460),@(1920,415),@(1920,620)
) (C 255 112 162 232) (C 255 152 204 246)

# Snow caps on distant cartoon peaks
function DrawSnowCap($px,$py,$w,$h) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $pts = @(
        (New-Object System.Drawing.PointF($px, $py)),
        (New-Object System.Drawing.PointF(($px - $w), ($py + $h))),
        (New-Object System.Drawing.PointF(($px - $w*0.35), ($py + $h*0.78))),
        (New-Object System.Drawing.PointF($px, ($py + $h*1.05))),
        (New-Object System.Drawing.PointF(($px + $w*0.4), ($py + $h*0.8))),
        (New-Object System.Drawing.PointF(($px + $w), ($py + $h)))
    )
    $p.AddPolygon($pts)
    $br = New-Object System.Drawing.SolidBrush((C 235 245 252 255))
    $g.FillPath($br, $p)
    $br.Dispose(); $p.Dispose()
}
DrawSnowCap 590 380 56 38
DrawSnowCap 1510 375 62 42

# 6. Sparkling bright turquoise ocean bay
FillRectGrad 0 545 $W 210 (C 255 34 198 228) (C 255 16 146 196) 90

# Sparkling cartoon wave highlights on water
$penWave = New-Object System.Drawing.Pen((C 150 220 252 255), 4)
$penWave.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
$penWave.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
foreach ($wv in @(
    @(640,595,85), @(820,612,110), @(1040,588,95), @(1160,618,130), @(910,645,105), @(1260,596,75), @(730,660,90)
)) {
    $g.DrawLine($penWave, $wv[0], $wv[1], ($wv[0]+$wv[2]), $wv[1])
}
$penWave.Dispose()

# Cute cartoon sailboats on the bay
function DrawBoat($bx,$by,$s,$sailCol) {
    $pHull = New-Object System.Drawing.Drawing2D.GraphicsPath
    $pHull.AddPolygon(@(
        (New-Object System.Drawing.PointF(($bx - 28*$s), $by)),
        (New-Object System.Drawing.PointF(($bx + 28*$s), $by)),
        (New-Object System.Drawing.PointF(($bx + 18*$s), ($by + 13*$s))),
        (New-Object System.Drawing.PointF(($bx - 18*$s), ($by + 13*$s)))
    ))
    $brH = New-Object System.Drawing.SolidBrush((C 255 236 86 74))
    $g.FillPath($brH, $pHull); $brH.Dispose(); $pHull.Dispose()

    $pSail = New-Object System.Drawing.Drawing2D.GraphicsPath
    $pSail.AddPolygon(@(
        (New-Object System.Drawing.PointF($bx, ($by - 48*$s))),
        (New-Object System.Drawing.PointF(($bx + 24*$s), ($by - 4*$s))),
        (New-Object System.Drawing.PointF($bx, ($by - 4*$s)))
    ))
    $brS = New-Object System.Drawing.SolidBrush($sailCol)
    $g.FillPath($brS, $pSail); $brS.Dispose(); $pSail.Dispose()

    $pSail2 = New-Object System.Drawing.Drawing2D.GraphicsPath
    $pSail2.AddPolygon(@(
        (New-Object System.Drawing.PointF(($bx - 3*$s), ($by - 36*$s))),
        (New-Object System.Drawing.PointF(($bx - 20*$s), ($by - 4*$s))),
        (New-Object System.Drawing.PointF(($bx - 3*$s), ($by - 4*$s)))
    ))
    $brS2 = New-Object System.Drawing.SolidBrush((C 255 255 245 210))
    $g.FillPath($brS2, $pSail2); $brS2.Dispose(); $pSail2.Dispose()
}
DrawBoat 885 602 1.05 (C 255 255 255 255)
DrawBoat 1145 580 0.72 (C 255 255 214 74)
DrawBoat 1020 638 0.85 (C 255 255 128 158)

# 7. Rolling sunlit cartoon hills (layered emerald / lime / lush meadow)
function DrawHill($x, $y, $w, $h, $cTop, $cBot) {
    $rect = New-Object System.Drawing.RectangleF($x, $y, $w, $h)
    $br = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, $cTop, $cBot, 90)
    $g.FillEllipse($br, $rect)
    $br.Dispose()
}
# Mid-distance left headland & right headland framing the bay
DrawHill -220 515 1120 420 (C 255 116 218 82) (C 255 58 172 78)
DrawHill 1140 500 1050 440 (C 255 104 214 96) (C 255 48 164 82)

# 8. Charming red-and-white striped cartoon lighthouse on right headland
$lhX = 1585; $lhY = 515
$pLh = New-Object System.Drawing.Drawing2D.GraphicsPath
$pLh.AddPolygon(@(
    (New-Object System.Drawing.PointF(($lhX - 18), ($lhY - 120))),
    (New-Object System.Drawing.PointF(($lhX + 18), ($lhY - 120))),
    (New-Object System.Drawing.PointF(($lhX + 30), $lhY)),
    (New-Object System.Drawing.PointF(($lhX - 30), $lhY))
))
$brW = New-Object System.Drawing.SolidBrush((C 255 255 252 246))
$g.FillPath($brW, $pLh)
$g.SetClip($pLh)
$brRed = New-Object System.Drawing.SolidBrush((C 255 242 68 72))
$g.FillRectangle($brRed, ($lhX - 35), ($lhY - 102), 70, 26)
$g.FillRectangle($brRed, ($lhX - 35), ($lhY - 52), 70, 26)
$g.ResetClip()
# Lantern room & dome
$brGlow = New-Object System.Drawing.SolidBrush((C 95 255 244 135))
$g.FillEllipse($brGlow, ($lhX - 42), ($lhY - 172), 84, 84); $brGlow.Dispose()
$brLantern = New-Object System.Drawing.SolidBrush((C 255 255 232 108))
$g.FillRectangle($brLantern, ($lhX - 16), ($lhY - 144), 32, 24); $brLantern.Dispose()
$brDark = New-Object System.Drawing.SolidBrush((C 255 56 66 84))
$g.FillRectangle($brDark, ($lhX - 24), ($lhY - 123), 48, 6)
$g.FillPie($brRed, ($lhX - 20), ($lhY - 164), 40, 40, 180, 180)
$brDark.Dispose(); $brRed.Dispose(); $brW.Dispose(); $pLh.Dispose()

# 9. Colourful storybook cartoon cottages on the left & right hills
function DrawCottage($cx, $cy, $s, $wallCol, $roofCol) {
    $w = 88*$s; $h = 58*$s
    $brWall = New-Object System.Drawing.SolidBrush($wallCol)
    $g.FillRectangle($brWall, [float]($cx - $w/2), [float]($cy - $h), [float]$w, [float]$h)
    $brWall.Dispose()
    # Chimney
    $brCh = New-Object System.Drawing.SolidBrush((C 255 186 88 74))
    $g.FillRectangle($brCh, [float]($cx + 16*$s), [float]($cy - $h - 32*$s), [float](14*$s), [float](28*$s))
    $brCh.Dispose()
    # Pitched roof
    $pRoof = New-Object System.Drawing.Drawing2D.GraphicsPath
    $pRoof.AddPolygon(@(
        (New-Object System.Drawing.PointF(($cx - $w*0.62), ($cy - $h + 4*$s))),
        (New-Object System.Drawing.PointF($cx, ($cy - $h - 40*$s))),
        (New-Object System.Drawing.PointF(($cx + $w*0.62), ($cy - $h + 4*$s)))
    ))
    $brRoof = New-Object System.Drawing.SolidBrush($roofCol)
    $g.FillPath($brRoof, $pRoof); $brRoof.Dispose(); $pRoof.Dispose()
    # Door & warm glowing windows
    $brDoor = New-Object System.Drawing.SolidBrush((C 255 128 72 48))
    $g.FillRectangle($brDoor, [float]($cx - 10*$s), [float]($cy - 32*$s), [float](20*$s), [float](32*$s)); $brDoor.Dispose()
    $brWin = New-Object System.Drawing.SolidBrush((C 255 255 240 142))
    $g.FillRectangle($brWin, [float]($cx - 34*$s), [float]($cy - 38*$s), [float](16*$s), [float](16*$s))
    $g.FillRectangle($brWin, [float]($cx + 18*$s), [float]($cy - 38*$s), [float](16*$s), [float](16*$s))
    $brWin.Dispose()
}
DrawCottage 485 574 0.95 (C 255 255 244 214) (C 255 242 84 82)
DrawCottage 605 596 0.82 (C 255 255 216 106) (C 255 62 152 224)
DrawCottage 1430 578 0.92 (C 255 255 232 238) (C 255 255 138 66)

# 10. Stylized cartoon trees (fluffy round lollipop trees & layered pines)
function DrawRoundTree($tx, $ty, $s, $c1, $c2) {
    $brTr = New-Object System.Drawing.SolidBrush((C 255 134 84 52))
    $g.FillRectangle($brTr, [float]($tx - 7*$s), [float]($ty - 42*$s), [float](14*$s), [float](45*$s)); $brTr.Dispose()
    $br1 = New-Object System.Drawing.SolidBrush($c1)
    $br2 = New-Object System.Drawing.SolidBrush($c2)
    $g.FillEllipse($br1, [float]($tx - 38*$s), [float]($ty - 102*$s), [float](76*$s), [float](72*$s))
    $g.FillEllipse($br2, [float]($tx - 26*$s), [float]($ty - 94*$s), [float](42*$s), [float](38*$s))
    $br1.Dispose(); $br2.Dispose()
}
DrawRoundTree 60 595 0.95 (C 255 46 176 74) (C 255 112 224 94)
DrawRoundTree 405 588 0.82 (C 255 66 196 86) (C 255 142 238 106)
DrawRoundTree 695 612 0.78 (C 255 40 166 78) (C 255 96 218 98)
DrawRoundTree 755 624 0.62 (C 255 255 154 186) (C 255 255 204 222) # blossom tree!
DrawRoundTree 1320 598 0.82 (C 255 46 176 74) (C 255 112 224 94)
DrawRoundTree 1715 585 1.12 (C 255 38 164 76) (C 255 102 218 96)
DrawRoundTree 1795 606 0.85 (C 255 255 178 64) (C 255 255 224 112) # sunny golden tree!

# 11. Foreground vibrant meadow hills (rich deeper emerald bottom so frosted-glass dock & white text pop)
DrawHill -300 660 1550 560 (C 255 82 204 78) (C 255 26 128 66)
DrawHill 620 695 1620 560 (C 255 62 188 76) (C 255 20 108 60)

# Gentle dark-teal vignette ONLY along very top 90px and bottom 280px so white clock/pills/dock stay super legible while keeping the scene bright & joyful
FillRectGrad 0 0 $W 145 (C 72 8 42 96) (C 0 8 42 96) 90
FillRectGrad 0 740 $W 340 (C 0 10 46 38) (C 125 8 36 32) 90

# 12. Colourful cartoon wildflowers scattered on foreground hills
$rand = New-Object System.Random(42)
$flowerCols = @(
    (C 255 255 228 72),
    (C 255 255 112 138),
    (C 255 255 255 255),
    (C 255 255 156 64),
    (C 255 148 214 255)
)
for ($i = 0; $i -lt 65; $i++) {
    $fx = $rand.Next(40, $W - 40)
    $fy = $rand.Next(710, $H - 25)
    $fr = $rand.Next(5, 11)
    $fc = $flowerCols[$rand.Next(0, $flowerCols.Count)]
    $brF = New-Object System.Drawing.SolidBrush($fc)
    $g.FillEllipse($brF, $fx - $fr, $fy - $fr, $fr*2, $fr*2)
    $brF.Dispose()
    $brC = New-Object System.Drawing.SolidBrush((C 255 255 208 42))
    $g.FillEllipse($brC, $fx - 3, $fy - 3, 6, 6)
    $brC.Dispose()
}

# Save crisp high-quality JPEG
$outJpg = Join-Path $PSScriptRoot "wallpaper.jpg"
$codec = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq "image/jpeg" }
$encParams = New-Object System.Drawing.Imaging.EncoderParameters(1)
$encParams.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter([System.Drawing.Imaging.Encoder]::Quality, 90L)
$bmp.Save($outJpg, $codec, $encParams)
$g.Dispose(); $bmp.Dispose()
Write-Output "SAVED=$outJpg ($((Get-Item $outJpg).Length) bytes)"
