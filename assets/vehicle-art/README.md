# Vehicle selector art

The website offers two original exterior studies for Pakistan, the local 2016–2018 Honda Civic X and the 2007 Suzuki Cultus. Their dimensions and details still need [visual accuracy review](../../docs/design/3d-guidelines.md). Neither uses manufacturer CAD, brand logos or licensed textures. Keep the studies within the vehicle and year scopes in the [artwork register](../vehicles/artwork.json). Never substitute a generic body, another year or a different model for a real vehicle.

From the repository root, run Blender 4.3 with the bundled Studio world and WebP support. Use a fresh background process as the script resets the scene between cars.

```sh
blender -b -noaudio -t 4 --python-exit-code 1 -P assets/vehicle-art/generate.py -- civic-x cultus-2007
```

Omit the arguments after `generate.py` to use the same two default models. Pass just one name after `--` to rebuild a single study. The seven generic shapes are optional original concept meshes. Use a separate preview directory for them. Set `VELOX_OUTPUT` to an alternate directory for previews. The default is `web/site/public/models/`. Each basename yields a self-contained glTF 2.0 binary and a transparent 920 × 543 WebP rendered from the same geometry. Cycles lighting stays in the poster. Use viewer environment lighting for the GLB.

The front faces **−X** with **+Y** up. Three.js frames the car from the front quarter using the ground plane and a centered orbit target. Change only the `Paint` material's base color using linear RGBA. The generator declares the corresponding sRGB hex defaults in `cars`. Load the selected GLB on demand and use the matching poster while loading or if WebGL is unavailable.

## Design checks

- `civic-x` approximates the pre-facelift 1.8 Oriel FC sedan with a 2.70 m wheelbase, 215/55 R16 tyre proportions, paired machined spokes, roof glass, a fixed rear quarter light, swept chrome brow and hooked red light bars. The unmarked `Badge mount` material is separate from `Paint`. The studio poster uses an azimuth of −41° and polar angle of 79°.
- `cultus-2007` approximates the five-door hatchback with a 2.365 m wheelbase, small wheels, black rub strips, framed rectangular lamps, rear wiper and two-tone rear light clusters. Exterior variations between trims remain subject to review.
- Check both GLBs with the Khronos glTF validator, inspect the matching posters and rotate the models under the website's viewer lighting. Confirm paint changes leave glass, lights, trim and tyres unchanged. These display studies are independent of the vehicle manufacturers.
