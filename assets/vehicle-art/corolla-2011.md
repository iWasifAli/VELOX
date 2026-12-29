# Corolla XLi exterior study

Original procedural study of the 2011 Pakistan-market Toyota Corolla XLi 1.3 VVT-i facelift. The geometry is a visual estimate for review. No manufacturer CAD, badge artwork, imported meshes, photos or textures are embedded.

## Visual comparisons

- [Pakistani street photography](https://github.com/iAhsanJaved/Pakistani-License-Number-Plates-Data-Set/tree/c55d61563d3ef4be0fb5e8d3499270720876fd03/Cars). Front views DSC_0550.jpg, DSC_0552.jpg, DSC_0553.jpg, DSC_0583.jpg and DSC_0856.JPG show the two horizontal body-colour grille bars, dip below the badge, raised corner indicators, lower intake and triangular bumper pockets. The illustrated cars vary in equipment. I used DSC_0552 and DSC_0553 for the unlit lower inserts.
- [Corolla sedan comparison images](https://github.com/ChrisStormm/CarClassifier/tree/bb34c7929d21912e36452041f0e6bdd95804c9c9/backend/input/car_data/test/Toyota%20Corolla%20Sedan%202012). The profile in 04480.jpg informed wheel spacing, doors, roof and the quarter pane. The rear in 03919.jpg informed the split trunk and quarter lights. Other markets, trim levels and years differ. I omitted contrasting US grille mesh, side skirts and spoilers.
- [Supplementary quarter view](https://github.com/AndrewLORTech/car-identifier/blob/1598f03ff44547d91863e7c777279390b3bac6da/cars_dataset/Toyota_Corolla/image%20%2837%29.jpg) for the leading arch, mirror placement and cowl geometry only.

## Scope

Warm white paint, black handles and mirror housings, plain fog inserts, pressed-style wheel covers and no sunroof are study choices. Exact XLi wheel covers, rear-light internals and mirror trim still need comparison with an identified 2011 local vehicle. The right-hand steering wheel, seat backs, mirror and dashboard are interior cues seen through the tinted windows. This is an exterior asset.

The wheelbase is 2.600 m. Wheel centres use X = −1.345 and +1.255 m. The front and rear plate surfaces are centred on Z = 0 in glTF with +Y up. The front uses X = −2.292 and Y = 0.410 m. The rear uses X = +2.244 and Y = 0.764 m. Each plain region is 0.460 × 0.124 m. The flat overlays sit 0.003 m farther outward, with matching front and rear normals. Check the overlays in both renderers.

Use Blender 4.3 with the shared generator and pass `corolla-2011`. The generator uses the existing cubic station and sampling utilities in `civic.py`. The production assets require visual, technical and rights reviews.
