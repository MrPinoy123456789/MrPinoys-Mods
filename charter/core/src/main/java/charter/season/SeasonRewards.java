package charter.season;

import charter.id.OrgId;
import charter.id.PlayerId;

/**
 * Where Valor and Renown go. They live in Charter Currency, so the host installs a port that runs its commands; with
 * none, nothing is paid. Coin goes through the payment port like every other Mark.
 */
public interface SeasonRewards {

    void valor(PlayerId player, int amount, String why);

    void renown(OrgId kingdom, int amount, String why);

    SeasonRewards NONE = new SeasonRewards() {
        @Override
        public void valor(PlayerId player, int amount, String why) {
        }

        @Override
        public void renown(OrgId kingdom, int amount, String why) {
        }
    };
}
