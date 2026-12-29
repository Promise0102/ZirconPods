// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.nio.file.*;
import java.util.*;

public final class ProductCatalogTest {
    private static int checks;
    private static void check(boolean value, String what) {
        checks++;
        if (!value) throw new AssertionError(what);
    }
    private static void verify(Path folder, Set<String> used, String path) throws Exception {
        check(path.matches("products/[a-z0-9_]+[.](webp|jpg|png)"),"Invalid asset name "+path);
        Path file = folder.resolve(path);
        check(Files.isRegularFile(file) && Files.size(file)>100, "Missing "+path);
        used.add(file.getFileName().toString());
    }
    public static void main(String[] args) throws Exception {
        Path assets=Paths.get(args[0]);
        Set<String> unverified=new HashSet<>(Arrays.asList("ky01","magician","openfeel_l"));
        Set<String> names=new HashSet<>(), hero=new HashSet<>();
        int coverage=0;
        for (String id:ModelCatalog.ids()) {
            String[] labels=ProductCatalog.colors(id);
            if(unverified.contains(id)) {
                check(labels.length==0 && ProductCatalog.asset(id,0).isEmpty(), "No substitute art for "+id);
                continue;
            }
            coverage++;
            check(labels.length>0, "Missing model "+id);
            Set<String> shades=new HashSet<>(), images=new HashSet<>();
            for(int i=0;i<labels.length;i++) {
                String photo=ProductCatalog.asset(id,i);
                check(!labels[i].trim().isEmpty() && shades.add(labels[i]),"Invalid color for "+id);
                check(labels[i].equals(ProductCatalog.colorName(id,i)),"Wrong color for "+id);
                check(images.add(photo),"Duplicate image within "+id);
                verify(assets,names,photo);
                hero.add(photo);
                String left=ProductCatalog.ear(id,i,true), right=ProductCatalog.ear(id,i,false);
                check(left.isEmpty()==right.isEmpty(),"Incomplete ear pair for "+id);
                if (!left.isEmpty()) {
                    verify(assets,names,left);
                    verify(assets,names,right);
                    check(!left.equals(right),"Wrong ear side "+id);
                }
            }
            check(ProductCatalog.asset(id,-1).equals(ProductCatalog.asset(id,0)),"negative index");
            check(ProductCatalog.normalize(id,999)==labels.length-1,"out of bounds");
            labels[0]="tampered";
            check(!ProductCatalog.colors(id)[0].equals("tampered"),"non-owning color array");
        }
        check(coverage==43,"mapped model count");
        check(hero.size()==97 && names.size()==181,"independent packaged image count");
        try (DirectoryStream<Path> entries=Files.newDirectoryStream(assets.resolve("products"))) {
            for (Path file:entries) check(names.remove(file.getFileName().toString()),"Unmapped asset "+file);
        }
        check(names.isEmpty(),"Catalogue entries without files");
        check(ProductCatalog.asset(null,2).isEmpty() && ProductCatalog.asset("unknown",0).isEmpty(),"unknown fallback");
        check(!ProductCatalog.sameSeries("earfeel_i7","zircon"),"distinct models");
        check(ProductCatalog.sameSeries("ceramics_mk2","ceramics_mk2_8912f"),"MK2 color continuity");
        check(ProductCatalog.sameSeries("ceramics_u","ceramics_u_hsc_2710"),"Ultra family");
        check(ProductCatalog.asset("ceramics_x",3).equals(ProductCatalog.asset("ceramics_x_7034",3)),"X family");
        check(ProductCatalog.initialColor("ceramics_x","ROSE Ceramics-X-Green") == 3,"Green");
        check(ProductCatalog.initialColor("explorer","EXPLORER-PINK") == 1,"Pink");
        check("explorer".equals(ModelCatalog.identify("EXPLORER-PINK")),"Explorer detection");
        check("ceramics_x_7034".equals(ModelCatalog.identify("CERAMICS-X-7034-GREEN")),"7034 detection");
        check("樱紫".equals(ProductCatalog.colorName("zircon",2)),"Zircon legacy color");
        String address="02:00:00:00:00:01", other="02:00:00:00:00:02";
        check(ProductCatalog.canFollow("earfree_i5",address,other),"saved audio-only user");
        check(!ProductCatalog.canFollow("earfree_i5",address,address),"same user");
        check(!ProductCatalog.canFollow("unknown",address,other),"no unknown activation");
        check(!ProductCatalog.canFollow("earfeel_i7","",other),"unavailable address");
        System.out.println("Product art: "+checks+" checks passed");
    }
}
