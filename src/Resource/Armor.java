import java.util.*;

public class Armor extends ResourceC
{
    public Armor()
    {
        this.type = RES.ARMOR;
        this.movable = true;
        this.harvestable = true;
        this.recipe = new Hashtable<RES, Double>()
        {{
            put(RES.FIBERS, 50.0);
            put(RES.METAL, 100.0);
            put(RES.CHARCOAL, 500.0);
        }};
    }

    public static void main(String[] args)
    {
        ResourceC r = new Armor();
        System.out.println(r.getRecipe());
    }
}
