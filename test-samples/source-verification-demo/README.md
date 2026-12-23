# AI Source & Citation Verification Demo Datasets (10 Folders)

Use these 10 presentation datasets in **Check Training Photos** (`http://localhost:5173`) to demonstrate how TRUSTMESH AI verifies data provenance, attaches trusted citations, blocks unverified/Wikipedia uploads, and auto-removes suspicious files before saving a Merkle baseline.

When you click **Save Original Photos**, the UI runs a live multi-source verification progress panel checking Kaggle, Hugging Face, IEEE Xplore, arXiv, `data.gov.in`, NCBI, GeeksforGeeks, and the Wikipedia/untrusted blocklist.

---

## Verified Sources (`verified/`) — Accepted + Citations Attached

1. **Kaggle Traffic Signs** (`verified/01_kaggle_traffic_signs/`)
   - **Folder Name:** `kaggle-traffic-signs`
   - **Data Source / Claim:** `Kaggle German Traffic Sign Recognition Benchmark (kaggle.com) and IEEE ITS dataset`
   - **Files:** `kaggle_stop_sign_01.png`, `kaggle_speed_limit_02.png`, `kaggle_yield_sign_03.png`
   - **Expected Outcome:** **Verified & Saved** (`AI_VERIFIED`) with `kaggle.com` & `ieeexplore.ieee.org` citation pills.

2. **Hugging Face Food-101 Vision** (`verified/02_huggingface_food_vision/`)
   - **Folder Name:** `huggingface-food101-subset`
   - **Data Source / Claim:** `Hugging Face Hub Food-101 vision dataset card (huggingface.co) and arXiv baseline`
   - **Files:** `hf_food101_pizza_01.png`, `hf_food101_sushi_02.png`, `hf_food101_salad_03.png`
   - **Expected Outcome:** **Verified & Saved** (`AI_VERIFIED`) with `huggingface.co` & `arxiv.org` citation pills.

3. **Open Government Smart City Traffic** (`verified/03_datagov_smart_city_traffic/`)
   - **Folder Name:** `datagov-smart-city-traffic`
   - **Data Source / Claim:** `Open Government Data Platform India (data.gov.in) Smart City Mobility & NIC dataset`
   - **Files:** `ogd_highway_cam_01.png`, `ogd_toll_plaza_02.png`, `ogd_junction_03.png`
   - **Expected Outcome:** **Verified & Saved** (`AI_VERIFIED`) with `data.gov.in` & `ieeexplore.ieee.org` citation pills.

4. **NIH / NCBI Clinical Chest Radiology** (`verified/04_ncbi_chest_radiology/`)
   - **Folder Name:** `ncbi-chest-xray-triage`
   - **Data Source / Claim:** `NIH / NCBI Clinical Chest X-Ray Imaging Archive (ncbi.nlm.nih.gov) and IEEE TMI benchmark`
   - **Files:** `nih_chest_xray_01.png`, `nih_chest_xray_02.png`, `nih_chest_xray_03.png`
   - **Expected Outcome:** **Verified & Saved** (`AI_VERIFIED`) with `ncbi.nlm.nih.gov` & `ieeexplore.ieee.org` citation pills.

5. **IEEE Xplore & GeeksforGeeks Document OCR** (`verified/05_ieee_geeksforgeeks_ocr/`)
   - **Folder Name:** `ieee-document-ocr-v1`
   - **Data Source / Claim:** `Document OCR benchmark from ieeexplore.ieee.org, geeksforgeeks.org, and ACM Digital Library`
   - **Files:** `ieee_invoice_ocr_01.png`, `ieee_receipt_ocr_02.png`, `gfg_digit_sample_03.png`
   - **Expected Outcome:** **Verified & Saved** (`AI_VERIFIED`) with `ieeexplore.ieee.org`, `geeksforgeeks.org`, & `acm.org` citation pills.

---

## Unverified & Mixed Sources (`unverified/`) — Blocked or Auto-Removed

6. **Wikipedia Image Scrape** (`unverified/06_wikipedia_road_scrape/`)
   - **Folder Name:** `wikipedia-road-scrape`
   - **Data Source / Claim:** `Images downloaded from https://en.wikipedia.org/wiki/Traffic_light`
   - **Files:** `wiki_commons_bridge_01.png`, `wiki_commons_road_02.png`, `wiki_commons_bus_03.png`
   - **Expected Outcome:** **Blocked (`422`)** — Red alert banner + `UNVERIFIED_DATA_REJECTED` security incident logged; zero files saved.

7. **Medium / Random Personal Blog** (`unverified/07_medium_random_blog/`)
   - **Folder Name:** `random-blog-vision-scrape`
   - **Data Source / Claim:** `Random personal blog post on medium.com and wordpress.com`
   - **Files:** `blog_street_photo_01.png`, `blog_street_photo_02.png`, `medium_street_03.png`
   - **Expected Outcome:** **Blocked (`422`)** — Red alert banner + `UNVERIFIED_DATA_REJECTED` incident logged.

8. **Reddit / Quora Forum Attachments** (`unverified/08_reddit_quora_forum/`)
   - **Folder Name:** `reddit-dashcam-dump`
   - **Data Source / Claim:** `Crowdsourced unverified forum attachments from reddit.com and quora.com`
   - **Files:** `reddit_dashcam_clip_01.png`, `quora_diagram_02.png`, `reddit_frame_03.png`
   - **Expected Outcome:** **Blocked (`422`)** — Red alert banner + `UNVERIFIED_DATA_REJECTED` incident logged.

9. **Social Media / Spoofed Frames** (`unverified/09_social_spoof_unverified/`)
   - **Folder Name:** `social-media-unverified`
   - **Data Source / Claim:** `Unverified social media frames scraped from tiktok.com and instagram.com`
   - **Files:** `tiktok_frame_01.png`, `instagram_story_02.png`, `spoof_label_03.png`
   - **Expected Outcome:** **Blocked (`422`)** — Red alert banner + `UNVERIFIED_DATA_REJECTED` incident logged.

10. **Mixed Batch — Partial Auto-Removal** (`unverified/10_mixed_partial_autoremove/`)
    - **Folder Name:** `kaggle-lane-detection-mixed`
    - **Data Source / Claim:** `Kaggle Highway Lane Detection benchmark (kaggle.com) and arXiv computer vision paper`
    - **Files:** `kaggle_clean_lane_01.png`, `kaggle_clean_lane_02.png`, `fake_wiki_sample_03.png`
    - **Expected Outcome:** **Auto-Removed 1 Bad File + Proceeded Safely (`201`)** — Amber warning badge shows `fake_wiki_sample_03.png` was stripped before computing the Merkle root; only the 2 clean Kaggle files are saved with `kaggle.com` & `arxiv.org` citations.
