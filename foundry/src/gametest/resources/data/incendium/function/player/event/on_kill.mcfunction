# test stand in: a Daybreaker kill always drops one gold nugget by the killer (Incendium rolls for it)
execute if items entity @s weapon.mainhand *[minecraft:custom_data~{incendium:{item:"daybreaker"}}] run summon item ~ ~ ~ {Item:{id:"minecraft:gold_nugget",count:1b},PickupDelay:10}
advancement revoke @s only incendium:technical/on_kill
