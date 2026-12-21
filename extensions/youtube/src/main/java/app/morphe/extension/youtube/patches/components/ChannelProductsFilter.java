package app.morphe.extension.youtube.patches.components;

import app.morphe.extension.shared.patches.components.BufferAsciiStrings;
import app.morphe.extension.shared.patches.components.ByteArrayFilterGroup;
import app.morphe.extension.shared.patches.components.ContextInterface;
import app.morphe.extension.shared.patches.components.Filter;
import app.morphe.extension.shared.patches.components.StringFilterGroup;
import app.morphe.extension.youtube.settings.Settings;

/**
 * Hides the products, merchandise and shopping links that a channel owner attaches to a video:
 * the product shelf below the player, the 'Products' section of the description,
 * and the product list of the engagement panel.
 */
@SuppressWarnings("unused")
public final class ChannelProductsFilter extends Filter {

    /**
     * Domain of the images of the shopping banners.
     */
    private static final String STORE_BANNER_DOMAIN = "gstatic.com/shopping";

    private final StringFilterGroup productShelves;
    private final StringFilterGroup productCard;
    private final ByteArrayFilterGroup productCardBuffer;

    public ChannelProductsFilter() {
        productShelves = new StringFilterGroup(
                Settings.HIDE_CHANNEL_PRODUCTS,
                "product_carousel", // Merchandise shelf below the video.
                "shopping_carousel.e", // Shopping shelf of the channel.
                "shopping_description_shelf.e", // Products section of the description.
                "shopping_description_item.e",
                "products_in_video", // Products panel of the video.
                "product_item",
                "shopping_overlay.e", // Affiliate/commission overlay of the player.
                "shopping_timely_shelf.", // Timely shopping shelf.
                "product_details",
                "shopping_item_card"
        );

        // Cards that link to a store are shared with other expandable components,
        // so they are only hidden when their buffer holds the store banner images.
        productCard = new StringFilterGroup(
                Settings.HIDE_CHANNEL_PRODUCTS,
                "expandable_metadata.e",
                "inline_expander"
        );

        productCardBuffer = new ByteArrayFilterGroup(
                null,
                STORE_BANNER_DOMAIN
        );

        addPathCallbacks(productShelves, productCard);
    }

    @Override
    public boolean isFiltered(ContextInterface contextInterface,
                              String identifier,
                              String accessibility,
                              CharSequence path,
                              byte[] buffer,
                              BufferAsciiStrings asciiStrings,
                              StringFilterGroup matchedGroup,
                              FilterContentType contentType,
                              int contentIndex) {
        if (matchedGroup == productCard) {
            return productCardBuffer.check(buffer).isFiltered();
        }

        return true;
    }
}
